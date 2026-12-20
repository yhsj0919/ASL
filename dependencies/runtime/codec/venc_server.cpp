#define VK_USE_PLATFORM_ANDROID_KHR
#include <vulkan/vulkan.h>
#include <android/hardware_buffer.h>
#include <media/NdkImageReader.h>
#include <android/log.h>
#include <android/trace.h>
#include <dlfcn.h>
#include "experiments/p010-gralloc/IMapper.h"
#include <dirent.h>
#include <jni.h>
#include <android/native_window_jni.h>
#include <android/hardware_buffer_jni.h>
#include <poll.h>
#include <media/NdkMediaCodec.h>
#include <media/NdkMediaFormat.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cerrno>
#include <cstring>
#include <cstdio>
#include <list>
#include <memory>
#include <mutex>
#include <shared_mutex>
#include <map>
#include <string>
#include <thread>
#include <vector>

#include "venc_proto.h"
#include "decode_readiness.h"

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "DroidDeckVenc", __VA_ARGS__)

namespace {

struct Mapping {
    uint8_t *data = nullptr;
    size_t size = 0;
};

constexpr int32_t kColorFormatYuv420SemiPlanar = 21;
constexpr uint32_t kBufferFlagKeyFrame = 1;
constexpr uint32_t kBufferFlagCodecConfig = 2;
constexpr int kTouchWidth = 1920, kTouchHeight = 1080;
constexpr int kRemoteTouchId = 31;

int32_t avc_profile(int32_t v4l2) {
    switch (v4l2) {
    case 0: return 1;
    case 1: return 0x10000;
    case 2: return 2;
    case 3: return 4;
    case 4: return 8;
    default: return 0;
    }
}

struct DmaBufSync {
    uint64_t flags;
};
constexpr unsigned long kDmaBufIoctlSync = _IOW('b', 0, DmaBufSync);
constexpr uint64_t kDmaBufSyncWrite = 2, kDmaBufSyncStart = 0, kDmaBufSyncEnd = 4;
constexpr int32_t kColorFormatYuv420Planar = 19;
constexpr int32_t kColorFormatYuvP010 = 54;
// A failed output format must not disable Surface decoding for other profiles.
struct SurfaceFailures { std::atomic_bool codec[VDEC_H264_HIGH10 + 1]{}; };



struct LinearYuvLayout {
    uint32_t stride, uv_offset, size;
};

// A duplicated DMA-BUF fd is the capability. The registry never owns the AImage.
// Remove visibility before waiting for all readers, then let the decoder recycle it.
struct ImageLease {
    void *image;
    AHardwareBuffer *buffer;
    LinearYuvLayout layout;
    uint32_t width, height;
    bool ten;
    std::shared_mutex access;
    std::atomic_bool &borrowed;
    bool used_by_encoder=false;
};
using BufferIdentity = std::pair<dev_t,ino_t>;
static std::mutex lease_lock;
static std::map<BufferIdentity,std::shared_ptr<ImageLease>> leases;

static void publish_image(int fd,void *image,AHardwareBuffer *buffer,LinearYuvLayout layout,
                          uint32_t w,uint32_t h,bool ten,std::atomic_bool &borrowed) {
    struct stat st{};
    if (fstat(fd,&st) || !st.st_ino) return;
    auto item=std::shared_ptr<ImageLease>(new ImageLease{image,buffer,layout,w,h,ten,{},borrowed});
    std::lock_guard<std::mutex> guard(lease_lock);
    leases.emplace(BufferIdentity{st.st_dev,st.st_ino},item);
}

static bool withdraw_image(void *image) {
    std::shared_ptr<ImageLease> item;
    {
        std::lock_guard<std::mutex> guard(lease_lock);
        for (auto it=leases.begin(); it!=leases.end(); ++it) {
            if (it->second->image!=image) continue;
            item=it->second;
            leases.erase(it);
            break;
        }
    }
    if (item) { std::unique_lock<std::shared_mutex> idle(item->access); }
    return item && item->used_by_encoder;
}

struct ImageRead {
    int scratch = -1;
    std::shared_ptr<ImageLease> item;
    std::shared_lock<std::shared_mutex> lock;
    ImageRead(const struct stat &st,const venc_dmabuf &in,const venc_config &c,bool ten) {
        std::lock_guard<std::mutex> guard(lease_lock);
        auto it=leases.find({st.st_dev,st.st_ino});
        if (it==leases.end()) return;
        auto &a=*it->second;
        if (a.width!=c.width || a.height!=c.height || a.ten!=ten ||
            a.layout.stride!=in.stride || a.layout.uv_offset!=in.uv_offset ||
            a.layout.size!=in.frame.bytes) return;
        item=it->second;
        lock=std::shared_lock<std::shared_mutex>(a.access);
        // withdraw_image waits for readers before the decoder can be destroyed.
        a.used_by_encoder=true; // Serialized by lease_lock, including withdrawal.
        a.borrowed.store(true, std::memory_order_relaxed);
    }
};

static AIMapper *load_graphics_mapper() {
    void *binder = dlopen("libbinder_ndk.so", RTLD_NOW | RTLD_LOCAL);
    if (!binder) return nullptr;
    using OpenHal = void *(*)(const char *, const char *, int);
    auto open = reinterpret_cast<OpenHal>(dlsym(binder, "AServiceManager_openDeclaredPassthroughHal"));
    if (!open) return nullptr;
    DIR *directory = opendir("/vendor/lib64/hw");
    if (!directory) return nullptr;
    AIMapper *result = nullptr;
    while (auto *entry = readdir(directory)) {
        std::string file(entry->d_name);
        if (file.size() <= 10 || file.compare(0, 7, "mapper.") || file.compare(file.size()-3, 3, ".so"))
            continue;
        auto name = file.substr(7, file.size()-10);
        void *library = open("mapper", name.c_str(), RTLD_NOW | RTLD_LOCAL);
        if (!library) continue;
        auto load = reinterpret_cast<decltype(&AIMapper_loadIMapper)>(dlsym(library,"AIMapper_loadIMapper"));
        if (load && load(&result)==AIMAPPER_ERROR_NONE && result &&
            result->version==AIMAPPER_VERSION_5 && result->v5.getStandardMetadata)
            break;
        result = nullptr;
        dlclose(library);
    }
    closedir(directory);
    return result;
}

struct MetadataReader {
    const uint8_t *data;
    size_t length;

    bool read(void *out, size_t size) {
        if (size > length) return false;
        if (out) memcpy(out, data, size);
        data += size;
        length -= size;
        return true;
    }

    bool number(uint64_t &out) { return read(&out, sizeof(out)); }

    bool skip_name() {
        uint64_t size{};
        return number(size) && size <= length && read(nullptr, static_cast<size_t>(size));
    }
};

static bool read_mapper_metadata(AIMapper &mapper, buffer_handle_t handle, int64_t kind,
                                 uint8_t *storage, size_t capacity, MetadataReader &result) {
    int size = mapper.v5.getStandardMetadata(handle, kind, storage, capacity);
    if (size < 0 || static_cast<size_t>(size)>capacity) return false;
    result = {storage, static_cast<size_t>(size)};
    static constexpr char type[] = "android.hardware.graphics.common.StandardMetadataType";
    uint64_t name_size{}, actual_kind{};
    if (result.number(name_size) && name_size == sizeof(type)-1 && result.length >= name_size &&
        !memcmp(result.data,type,name_size)) {
        return result.read(nullptr,name_size) && result.number(actual_kind) &&
            actual_kind==static_cast<uint64_t>(kind);
    }
    // Stable-C implementations may return only the typed payload.
    result = {storage, static_cast<size_t>(size)};
    return true;
}

struct PlaneMetadata {
    uint64_t id;
    unsigned width, height;
    bool p010;
    uint32_t pitch, uv, allocation;
};

static bool read_linear_planes(AIMapper *mapper, buffer_handle_t handle,
                               unsigned width, unsigned height, bool p010, PlaneMetadata &out) {
    uint8_t metadata[1024];
    MetadataReader reader{};
    uint32_t fourcc{};
    uint64_t modifier{}, allocation{};
    constexpr uint32_t p010_fourcc = 'P' | ('0'<<8) | ('1'<<16) | ('0'<<24);
    constexpr uint32_t nv12_fourcc = 'N' | ('V'<<8) | ('1'<<16) | ('2'<<24);
    const unsigned sample_bytes = p010 ? 2 : 1;
    const unsigned row_bytes = width * sample_bytes;
    if (!read_mapper_metadata(*mapper,handle,7,metadata,sizeof(metadata),reader) ||
        !reader.read(&fourcc,sizeof(fourcc)) || reader.length || fourcc!=(p010 ? p010_fourcc : nv12_fourcc) ||
        !read_mapper_metadata(*mapper,handle,8,metadata,sizeof(metadata),reader) ||
        !reader.number(modifier) || reader.length || modifier ||
        !read_mapper_metadata(*mapper,handle,10,metadata,sizeof(metadata),reader) ||
        !reader.number(allocation) || reader.length || !allocation || allocation>UINT32_MAX ||
        !read_mapper_metadata(*mapper,handle,15,metadata,sizeof(metadata),reader))
        return false;
    uint64_t count{};
    if (!reader.number(count) || count!=2) return false;
    uint64_t offset[2], pitch[2], size[2];
    for (unsigned plane=0; plane<2; ++plane) {
        uint64_t components{}, step{}, samples{}, rows{}, sx{}, sy{};
        if (!reader.number(components) || components!=plane+1) return false;
        for (unsigned i=0; i<components; ++i)
            if (!reader.skip_name() || !reader.read(nullptr,3*sizeof(uint64_t))) return false;
        if (!reader.number(offset[plane]) || !reader.number(step) || !reader.number(pitch[plane]) ||
            !reader.number(samples) || !reader.number(rows) || !reader.number(size[plane]) ||
            !reader.number(sx) || !reader.number(sy) || step!=8*sample_bytes*(plane+1) ||
            sx!=plane+1 || sy!=plane+1 || samples<width/(plane+1) || rows<height/(plane+1) ||
            pitch[plane]<row_bytes || pitch[plane]>allocation ||
            offset[plane]>allocation || size[plane]>allocation-offset[plane] ||
            pitch[plane]*(height/(plane+1)-1)+row_bytes>size[plane])
            return false;
    }
    if (reader.length || offset[0] || offset[1]<size[0] || pitch[0]!=pitch[1] || offset[1]%pitch[0])
        return false;
    out={0,width,height,p010,static_cast<uint32_t>(pitch[0]),
         static_cast<uint32_t>(offset[1]),static_cast<uint32_t>(allocation)};
    return true;
}

// Only immutable gralloc geometry is shared across leases. A new native handle
// can have different FD numbers. Validate it and synchronize every time.
struct PlaneCache {
    PlaneMetadata entries[32]{};
    unsigned next{}, hits{}, misses{};
};

static int linear_yuv_dmabuf(AHardwareBuffer *buffer, unsigned width, unsigned height, bool p010,
                            LinearYuvLayout &layout, PlaneCache &cache) {
    using GetHandle = buffer_handle_t (*)(const AHardwareBuffer *);
    static const auto get_handle = reinterpret_cast<GetHandle>(
        dlsym(RTLD_DEFAULT,"AHardwareBuffer_getNativeHandle"));
    static AIMapper *mapper = load_graphics_mapper();
    if (!mapper || !get_handle || (width|height)&1) return -1;
    auto handle = get_handle(buffer);
    if (!handle || handle->numFds<1 || handle->numFds>16) return -1;
    using GetId = int (*)(const AHardwareBuffer *, uint64_t *);
    static const auto get_id = reinterpret_cast<GetId>(dlsym(RTLD_DEFAULT,"AHardwareBuffer_getId"));
    uint64_t id{};
    PlaneMetadata m{};
    const bool keyed = get_id && !get_id(buffer,&id) && id;
    if (keyed) {
        for (const auto &entry : cache.entries) {
            if (entry.id==id && entry.width==width && entry.height==height && entry.p010==p010) {
                m=entry;
                ++cache.hits;
                break;
            }
        }
    }
    if (!m.id) {
        if (!read_linear_planes(mapper,handle,width,height,p010,m)) return -1;
        ++cache.misses;
        if (keyed) {
            m.id=id;
            cache.entries[cache.next++ % (sizeof(cache.entries)/sizeof(cache.entries[0]))]=m;
        }
    }
    const uint64_t allocation=m.allocation;
    // Mapper reports the pixel allocation. The DMA heap can page-align its FD size.
    const uint64_t page_size = getpagesize();
    const uint64_t padded_size = (allocation + page_size - 1) / page_size * page_size;
    int unique = -1;
    uint32_t fd_size = 0;
    for (int i=0; i<handle->numFds; ++i) {
        int fd=handle->data[i];
        const off_t size = lseek(fd,0,SEEK_END);
        if (size < 0 || static_cast<uint64_t>(size)>UINT32_MAX) continue;
        const auto bytes = static_cast<uint64_t>(size);
        if (bytes!=allocation && bytes!=padded_size) continue;
        DmaBufSync sync={kDmaBufSyncStart | 1};
        if (ioctl(fd,kDmaBufIoctlSync,&sync)) continue;
        sync.flags=kDmaBufSyncEnd | 1;
        if (ioctl(fd,kDmaBufIoctlSync,&sync) || unique>=0) return -1;
        unique=fd;
        fd_size=static_cast<uint32_t>(size);
    }
    if (unique<0) return -1;
    layout={m.pitch,m.uv,fd_size};
    return unique;
}


#include "ahb_nv12_gpu.h"

// Leave one ImageReader slot available for a frame that needs transfer.
constexpr unsigned kNv12DirectLeaseLimit = 8;
constexpr unsigned kTranscodeLeaseLimit = kNv12DirectLeaseLimit + VENC_PIPE_DEPTH;
constexpr unsigned kP010DirectLeaseLimit = 3;

static const char *decoder_mime(uint32_t codec) {
    switch (codec) {
    case VENC_H264:
    case VDEC_H264_HIGH10: return "video/avc";
    case VENC_HEVC:
    case VDEC_HEVC_MAIN10: return "video/hevc";
    case VDEC_VP9_PROFILE0:
    case VDEC_VP9_PROFILE2: return "video/x-vnd.on2.vp9";
    case VDEC_AV1_MAIN8:
    case VDEC_AV1_MAIN10: return "video/av01";
    case VDEC_VVC_MAIN10: return "video/vvc";
    default: return nullptr;
    }
}

static bool decoder_p010(uint32_t codec) {
    return codec == VDEC_HEVC_MAIN10 || codec == VDEC_VP9_PROFILE2 || codec == VDEC_AV1_MAIN10 ||
           codec == VDEC_VVC_MAIN10 || codec == VDEC_H264_HIGH10;
}
static void log_codec_name(AMediaCodec *codec, const char *operation, const char *mime,
                           uint32_t width, uint32_t height) {
    using GetName = media_status_t (*)(AMediaCodec *, char **);
    using ReleaseName = void (*)(AMediaCodec *, char *);
    static auto get_name = (GetName)dlsym(RTLD_DEFAULT, "AMediaCodec_getName");
    static auto release_name = (ReleaseName)dlsym(RTLD_DEFAULT, "AMediaCodec_releaseName");
    char *name = nullptr;
    if (get_name && get_name(codec, &name) != AMEDIA_OK) name = nullptr;
    LOG("%s %s %ux%u with %s", operation, mime, width, height,
        name ? name : "MediaCodec");
    if (name && release_name) release_name(codec, name);
}

#include "decode_output_pool.h"
class Decoder {
    PoolReader pool;
public:
    explicit Decoder(SurfaceFailures &surface_failed) : surface_failed_(surface_failed) {}
    ~Decoder() { release(); }

    void release() {
        for (auto &capture : captures_) finish_capture_write(capture);
        readiness_.reset();
        pending_output_ = -1;
        if (codec_) {
            AMediaCodec_stop(codec_);
            AMediaCodec_delete(codec_);
            codec_ = nullptr;
        }
        for (uint32_t i=0; i<VDEC_MAX_SURFACES; ++i) release_capture(i);
        release_surface();
        if (bitstream_) munmap((void *)bitstream_, bitstream_size_);
        bitstream_ = nullptr;
    }

    bool configure(const vdec_config &c, int fd) {
        release();
        const uint32_t bytes_per_sample = decoder_p010(c.codec) ? 2 : 1;
        if (!decoder_mime(c.codec) || c.width < 16 || c.height < 16 ||
            (uint64_t)c.width * bytes_per_sample > c.stride || c.rows < c.height || c.bitstreams == 0 ||
            c.bitstreams > VENC_MAX_BUFFERS || c.bitstream_size == 0) {
            LOG("bad decoder config: %ux%u stride %u rows %u, %u bitstreams", c.width, c.height, c.stride, c.rows,
                c.bitstreams);
            return false;
        }
        bitstream_size_ = (size_t)c.bitstreams * c.bitstream_size;
        void *p = mmap(nullptr, bitstream_size_, PROT_READ, MAP_SHARED, fd, 0);
        if (p == MAP_FAILED) {
            LOG("could not map the bitstream buffers: %s", strerror(errno));
            return false;
        }
        bitstream_ = (const uint8_t *)p;
        config_ = c;
        const bool use_surface = c.type == VDEC_CONFIG_SURFACE && !surface_failed_.codec[c.codec].load();
        if (use_surface && !decoder_p010(c.codec) &&
            c.width % 4 == 0 && c.height % 2 == 0 && c.stride % 4 == 0 &&
            c.rows % 2 == 0) {
            gpu_ = std::make_unique<GpuYuvTransfer>();
            borrowed_.store(false, std::memory_order_relaxed);
            // Reserve one acquisition for the copy path. Bound extra NV12 storage
            // to four UHD frames and retry the smaller reader on constrained devices.
            auto open_reader = [&](unsigned capacity) {
                nv12_capacity_ = capacity;
                if (uint64_t(c.width)*c.height==3840u*2160u) {
                    if(pool.open(c.width,c.height,capacity+1)) {
                        surface_=pool.window;
                        codec_=create(c,true);
                        if(!codec_) codec_=create(c,false);
                        if(codec_) return;
                    }
                    pool.reset();
                    surface_=nullptr;
                }
                if (AImageReader_newWithUsage(c.width, c.height, AIMAGE_FORMAT_PRIVATE,
                        AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE, capacity + 1, &reader_) == AMEDIA_OK &&
                    AImageReader_getWindow(reader_, &surface_) == AMEDIA_OK && surface_) {
                    codec_ = create(c, true);
                    if (!codec_) codec_ = create(c, false);
                }
            };
            if (gpu_->available()) {
                if (uint64_t(c.stride) * c.rows <= 3840u * 2160u) {
                    open_reader(kTranscodeLeaseLimit);
                    if (!codec_ && reader_) {
                        AImageReader_delete(reader_);
                        reader_ = nullptr;
                        surface_ = nullptr;
                    }
                }
                if (!codec_) open_reader(kNv12DirectLeaseLimit);
            }
            if (!codec_) release_surface();
        }
        if (!codec_ && use_surface && decoder_p010(c.codec)) {
            if (c.width % 4 == 0 && c.height % 2 == 0 && c.stride % 4 == 0 && c.rows % 2 == 0) {
                gpu_ = std::make_unique<GpuYuvTransfer>(true);
                if (gpu_->available())
                    open_p010_surface(c, AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE);
                if (!codec_) release_surface();
            }
            if (!codec_) open_p010_surface(c, 0);
        }
        if (!codec_ && reader_) release_surface();
        if (!codec_) {
            codec_ = create(c, true);
            if (!codec_) codec_ = create(c, false);
        }
        if (!codec_) {
            LOG("no %s decoder for %ux%u", decoder_mime(c.codec), c.width, c.height);
            release();
            return false;
        }
        src_stride_ = (int32_t)(c.width * bytes_per_sample);
        src_rows_ = (int32_t)c.height;
        src_width_ = (int32_t)c.width;
        src_height_ = (int32_t)c.height;
        src_planar_ = false;
        src_p010_ = false;
        shown_ = false;
        eos_ = false;
        log_codec_name(codec_, "decoding", decoder_mime(c.codec), c.width, c.height);
        LOG("ASL decode output configured: %s", surface_ ? (gpu_ ? (decoder_p010(config_.codec) ? "Mali P010" : "Mali NV12") : "P010 surface") : "byte buffer");
        return true;
    }

    void release_capture(uint32_t index) {
        if (index >= VDEC_MAX_SURFACES) return;
        finish_capture_write(captures_[index]);
        release_raw(index);
        if (gpu_) gpu_->release_target(captures_[index].fd);
        drop(captures_[index]);
    }

    int raw_fd(uint32_t index) const {
        return index<VDEC_MAX_SURFACES ? captures_[index].raw_fd : -1;
    }

    vdec_raw_layout raw_layout(uint32_t index) const {
        if (raw_fd(index)<0) return {-1,0,0,0};
        const auto &layout=captures_[index].layout;
        return {0,layout.stride,layout.uv_offset,layout.size};
    }

    void release_raw(uint32_t index) {
        if (index>=VDEC_MAX_SURFACES || !captures_[index].image) return;
        const bool encoded=withdraw_image(captures_[index].image);
        if(pool.reader) pool.put(static_cast<jobject>(captures_[index].image),
                encoded?captures_[index].raw_fd:-1);
        else AImage_delete(static_cast<AImage*>(captures_[index].image));
        captures_[index].image=nullptr;
        captures_[index].raw_fd=-1;
        --held_images_;
    }

    void capture(const vdec_capture &c, int fd) {
        if (c.index >= VDEC_MAX_SURFACES) {
            close(fd);
            return;
        }
        Capture &cap = captures_[c.index];
        release_capture(c.index);
        // NV12 surface decode only exports an AImage or writes the DMA-BUF via Vulkan.
        if (surface_ && gpu_ && !decoder_p010(config_.codec)) {
            cap = {fd, nullptr, c.size};
            return;
        }
        void *p = mmap(nullptr, c.size, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
        if (p == MAP_FAILED) {
            LOG("could not map capture buffer %u: %s", c.index, strerror(errno));
            close(fd);
            return;
        }
        cap = {fd, (uint8_t *)p, c.size};
    }

    bool supports_capture_fence(uint32_t index) {
        if (index >= VDEC_MAX_SURFACES || captures_[index].fd < 0) return false;
        dma_buf_export_sync_file probe{DMA_BUF_SYNC_READ, -1};
        if (ioctl(captures_[index].fd, DMA_BUF_IOCTL_EXPORT_SYNC_FILE, &probe) < 0) return false;
        if (probe.fd >= 0) close(probe.fd);
        if (readiness_) return true;
        auto helper = std::make_unique<DecodeReadinessPool>();
        if (!helper->initialize()) return false;
        readiness_ = std::move(helper);
        return true;
    }

    int submit(const vdec_packet &p) {
        const bool tracing = ATrace_isEnabled();
        const bool fenced = p.type == VDEC_SUBMIT_FENCED;
        if (fenced && (p.capture >= VDEC_MAX_SURFACES || captures_[p.capture].fd < 0))
            return -1;
        if (fenced && !readiness_) {
            auto helper = std::make_unique<DecodeReadinessPool>();
            if (!helper->initialize()) {
                LOG("ASL decode write fence unavailable");
                return -1;
            }
            readiness_ = std::move(helper);
        }
        if (!codec_ || eos_ || p.input >= config_.bitstreams || !p.bytes || p.bytes > config_.bitstream_size)
            return -1;
        if (fenced && !gpu_) {
            // Check prior readers before entering CPU cache sync or taking a
            // codec input slot. A retry lets the client drain earlier output.
            pollfd reservation{captures_[p.capture].fd, POLLOUT, 0};
            int ready;
            do { ready = poll(&reservation, 1, 0); }
            while (ready < 0 && errno == EINTR);
            if (ready == 0) return 1;
            if (ready < 0 || !(reservation.revents & POLLOUT) ||
                (reservation.revents & (POLLERR | POLLHUP | POLLNVAL))) return -1;
        }
        // Let the client drain ready output before retrying a full input queue.
        ssize_t in = AMediaCodec_dequeueInputBuffer(codec_, 0);
        if (in == AMEDIACODEC_INFO_TRY_AGAIN_LATER) return 1;
        if (in < 0) return -1;
        size_t capacity = 0;
        uint8_t *dst = AMediaCodec_getInputBuffer(codec_, (size_t)in, &capacity);
        if (!dst || capacity < p.bytes) {
            AMediaCodec_queueInputBuffer(codec_, (size_t)in, 0, 0, 0, 0);
            return -1;
        }
        memcpy(dst, bitstream_ + (size_t)p.input * config_.bitstream_size, p.bytes);
        bool armed = true;
        if (fenced) {
            if (tracing) {
                char label[64];
                std::snprintf(label, sizeof(label), "ASL decode arm %lld", static_cast<long long>(p.pts_us));
                ATrace_beginSection(label);
            }
            armed = arm_capture_write(captures_[p.capture], p.pts_us);
            if (tracing) ATrace_endSection();
        }
        if (!armed) {
            LOG("ASL could not arm decode write fence, token=%lld", static_cast<long long>(p.pts_us));
            AMediaCodec_queueInputBuffer(codec_, (size_t)in, 0, 0, 0, 0);
            return -1;
        }
        if (tracing) {
            char label[64];
            std::snprintf(label, sizeof(label), "ASL decode input %lld", static_cast<long long>(p.pts_us));
            ATrace_beginSection(label);
        }
        const auto queued = AMediaCodec_queueInputBuffer(codec_, (size_t)in, 0, p.bytes, p.pts_us, 0);
        if (tracing) ATrace_endSection();
        if (queued == AMEDIA_OK)
            return 0;
        if (fenced) finish_capture_write(captures_[p.capture]);
        return -1;
    }

    int drain() {
        if (!codec_) return -1;
        if (eos_) return 0;
        ssize_t in = AMediaCodec_dequeueInputBuffer(codec_, 20000);
        if (in == AMEDIACODEC_INFO_TRY_AGAIN_LATER) return 1;
        if (in < 0 || AMediaCodec_queueInputBuffer(codec_, (size_t)in, 0, 0, 0,
                                                  AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM) != AMEDIA_OK)
            return -1;
        eos_ = true;
        return 0;
    }

    int flush() {
        bool fences_released = true;
        for (auto &capture : captures_) {
            if (!finish_capture_write(capture)) fences_released = false;
        }
        if (!codec_ || AMediaCodec_flush(codec_) != AMEDIA_OK) return -1;
        pending_output_ = -1;
        eos_ = false;
        shown_ = false;
        return fences_released ? 0 : -1;
    }

    vdec_event receive(uint32_t capture, bool peek = false, ssize_t *deferred_release = nullptr,
                       bool keep_backing = false, int64_t timeout_us = 20000) {
        vdec_event event{VDEC_EVENT, -1, 0, 0, 0};
        if (!codec_ || (!peek && (capture >= VDEC_MAX_SURFACES || captures_[capture].fd < 0)))
            return event;
        AMediaCodecBufferInfo info{};
        for (;;) {
            ssize_t out = pending_output_;
            if (out >= 0)
                info = pending_info_;
            else {
                const bool trace = ATrace_isEnabled();
                if (trace) ATrace_beginSection("ASL decode dequeue");
                out = AMediaCodec_dequeueOutputBuffer(codec_, &info, timeout_us);
                if (trace) {
                    ATrace_endSection();
                    if (out >= 0 && info.size > 0) {
                        char label[64];
                        std::snprintf(label, sizeof(label), "ASL decode taken %lld",
                                      static_cast<long long>(info.presentationTimeUs));
                        ATrace_beginSection(label);
                        ATrace_endSection();
                    }
                }
            }
            if (out == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED) {
                read_format();
                continue;
            }
            if (out == AMEDIACODEC_INFO_OUTPUT_BUFFERS_CHANGED) continue;
            if (out == AMEDIACODEC_INFO_TRY_AGAIN_LATER) {
                event.status = 1;
                break;
            }
            if (out < 0) break;
            event.status = 0;
            event.pts_us = info.presentationTimeUs;
            if (info.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM)
                event.flags |= VDEC_EVENT_EOS;
            if (peek && info.size > 0) {
                pending_output_ = out;
                pending_info_ = info;
                event.flags |= VDEC_EVENT_FRAME;
                return event;
            }
            pending_output_ = -1;
            if (surface_ && info.size > 0) {
                const bool trace_p010 = decoder_p010(config_.codec) && ATrace_isEnabled();
                if (trace_p010) {
                    char label[96];
                    struct stat capture_stat{};
                    fstat(captures_[capture].fd, &capture_stat);
                    std::snprintf(label, sizeof(label), "ASL P010 frame %lld inode=%llu",
                                  static_cast<long long>(info.presentationTimeUs),
                                  static_cast<unsigned long long>(capture_stat.st_ino));
                    ATrace_beginSection(label);
                }
                const bool delivered = receive_surface(out, info, captures_[capture], keep_backing);
                if (trace_p010) ATrace_endSection();
                if (delivered) {
                    event.reserved = captures_[capture].image ? 1 : 0;
                    event.flags |= VDEC_EVENT_FRAME;
                    if (!surface_confirmed_) {
                        LOG("ASL %s first frame delivered", gpu_ ? (decoder_p010(config_.codec) ? "Mali P010" : "Mali NV12") : "P010 surface");
                        surface_confirmed_ = true;
                    }
                } else {
                    // Once packets have been submitted, the current decoder's
                    // references cannot be carried to a byte-buffer decoder.
                    surface_failed_.codec[config_.codec].store(true);
                    event.status = -1;
                    LOG("ASL %s delivery failed", gpu_ ? (decoder_p010(config_.codec) ? "Mali P010" : "Mali NV12") : "P010 surface");
                }
                return event;
            }
            if (info.size > 0) {
                size_t size = 0;
                ATrace_beginSection("ASL decode output copy");
                const uint8_t *data = AMediaCodec_getOutputBuffer(codec_, (size_t)out, &size);
                if (data && info.offset >= 0 && (size_t)info.offset + (size_t)info.size <= size &&
                    copy(data + info.offset, (size_t)info.size, captures_[capture]))
                    event.flags |= VDEC_EVENT_FRAME;
                else
                    event.status = -1;
                ATrace_endSection();
            }
            if (deferred_release && (event.flags & VDEC_EVENT_FRAME))
                *deferred_release = out;
            else
                release_output(out);
            break;
        }
        return event;
    }

    void release_output(ssize_t index) {
        if (index < 0) return;
        ATrace_beginSection("ASL decode output release");
        AMediaCodec_releaseOutputBuffer(codec_, (size_t)index, false);
        ATrace_endSection();
    }

    vdec_event receive_pending(const vdec_receive_pending &request, ssize_t *deferred_release) {
        auto output = receive(0, true, nullptr, false, request.type == VDEC_TRY_RECEIVE_PENDING ? 0 : 20000);
        if (output.status || !(output.flags & VDEC_EVENT_FRAME)) return output;
        for (uint32_t slot = 0; slot < VDEC_MAX_SURFACES; ++slot) {
            if (request.tokens[slot] && request.tokens[slot] == output.pts_us) {
                auto event = receive(slot, false, deferred_release, request.keep_backing[slot]);
                const bool tracing = ATrace_isEnabled();
                if (tracing && captures_[slot].fenced_token) {
                    char label[64];
                    struct stat backing{};
                    if (fstat(captures_[slot].fd, &backing) == 0) {
                        std::snprintf(label, sizeof(label), "ASL decode publish %lld inode=%llu",
                                      static_cast<long long>(output.pts_us),
                                      static_cast<unsigned long long>(backing.st_ino));
                    } else {
                        std::snprintf(label, sizeof(label), "ASL decode publish %lld",
                                      static_cast<long long>(output.pts_us));
                    }
                    ATrace_beginSection(label);
                }
                const bool has_fence = captures_[slot].fenced_token != 0;
                if (!finish_capture_write(captures_[slot])) event.status = -1;
                if (tracing && has_fence) ATrace_endSection();
                return event;
            }
        }
        output.status = -1;
        return output;
    }

    bool decode(const vdec_packet &p, bool *frame) {
        *frame = false;
        if (!codec_ || surface_ || p.capture >= VDEC_MAX_SURFACES || !captures_[p.capture].data || p.input >= config_.bitstreams ||
            p.bytes == 0 || p.bytes > config_.bitstream_size)
            return false;
        auto start = std::chrono::steady_clock::now();
        ssize_t in = AMediaCodec_dequeueInputBuffer(codec_, 20000);
        if (in < 0) return false;
        size_t capacity = 0;
        uint8_t *dst = AMediaCodec_getInputBuffer(codec_, (size_t)in, &capacity);
        if (!dst || capacity < p.bytes) {
            AMediaCodec_queueInputBuffer(codec_, (size_t)in, 0, 0, 0, 0);
            return false;
        }
        memcpy(dst, bitstream_ + (size_t)p.input * config_.bitstream_size, p.bytes);
        if (AMediaCodec_queueInputBuffer(codec_, (size_t)in, 0, p.bytes, (uint64_t)std::max<int64_t>(p.pts_us, 0), 0) !=
            AMEDIA_OK)
            return false;
        auto wait = std::chrono::milliseconds(shown_ ? 25 : 250);
        while (std::chrono::steady_clock::now() - start < wait) {
            AMediaCodecBufferInfo info;
            ssize_t o = AMediaCodec_dequeueOutputBuffer(codec_, &info, 2000);
            if (o == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED) {
                read_format();
                continue;
            }
            if (o < 0) continue;
            size_t size = 0;
            uint8_t *data = AMediaCodec_getOutputBuffer(codec_, (size_t)o, &size);
            if (data && info.size > 0 && (size_t)info.offset + (size_t)info.size <= size)
                *frame = copy(data + info.offset, (size_t)info.size, captures_[p.capture]) || *frame;
            AMediaCodec_releaseOutputBuffer(codec_, (size_t)o, false);
            if (info.presentationTimeUs >= p.pts_us) break;
        }
        shown_ = shown_ || *frame;
        return true;
    }

private:
    struct Capture {
        int fd = -1;
        uint8_t *data = nullptr;
        size_t size = 0;
        void *image = nullptr;
        int raw_fd = -1;
        LinearYuvLayout layout{};
        int64_t fenced_token = 0;
        bool cpu_write = false;
    };
    std::unique_ptr<DecodeReadinessPool> readiness_;
    unsigned held_images_ = 0;
    std::atomic_bool borrowed_{false};
    unsigned nv12_capacity_ = kNv12DirectLeaseLimit;
    struct { unsigned keep, busy, limit, layout; } transfer_reason_{};
    PlaneCache planes_{};
    bool raw_started_ = false;

    bool arm_capture_write(Capture &capture, int64_t token) {
        // A CPU writer must enter the cache-coherency interval before installing
        // its reservation fence, or DMA_BUF_SYNC_START waits for that same fence.
        if (!gpu_) {
            DmaBufSync sync{kDmaBufSyncStart | kDmaBufSyncWrite};
            const bool tracing = ATrace_isEnabled();
            if (tracing) ATrace_beginSection("ASL fence CPU sync start");
            const bool writable = sync_capture(capture.fd, sync);
            if (tracing) ATrace_endSection();
            if (!writable) return false;
            capture.cpu_write = true;
        }
        capture.fenced_token = token;
        if (readiness_->arm(capture.fd, token)) return true;
        finish_capture_write(capture);
        return false;
    }

    bool finish_capture_write(Capture &capture) {
        if (!capture.fenced_token) return true;
        bool published = true;
        if (capture.cpu_write) {
            DmaBufSync sync{kDmaBufSyncEnd | kDmaBufSyncWrite};
            published = sync_capture(capture.fd, sync);
            capture.cpu_write = false;
        }
        const bool released = readiness_->signal(capture.fenced_token);
        if (released) capture.fenced_token = 0;
        return published && released;
    }

    static void drop(Capture &c) {
        if (c.data) munmap(c.data, c.size);
        if (c.fd >= 0) close(c.fd);
        c = Capture();
    }

    AMediaCodec *create(const vdec_config &c, bool low_latency) {
        const char *mime = decoder_mime(c.codec);
        AMediaCodec *codec = AMediaCodec_createDecoderByType(mime);
        if (!codec) return nullptr;
        AMediaFormat *f = AMediaFormat_new();
        AMediaFormat_setString(f, AMEDIAFORMAT_KEY_MIME, mime);
        AMediaFormat_setInt32(f, AMEDIAFORMAT_KEY_WIDTH, (int32_t)c.width);
        AMediaFormat_setInt32(f, AMEDIAFORMAT_KEY_HEIGHT, (int32_t)c.height);
        AMediaFormat_setInt32(f, AMEDIAFORMAT_KEY_COLOR_FORMAT,
            decoder_p010(c.codec) ? kColorFormatYuvP010 : kColorFormatYuv420SemiPlanar);
        AMediaFormat_setInt32(f, AMEDIAFORMAT_KEY_MAX_INPUT_SIZE, (int32_t)c.bitstream_size);
        if (low_latency) {
            AMediaFormat_setInt32(f, "low-latency", 1);
            AMediaFormat_setInt32(f, "vendor.qti-ext-dec-low-latency.enable", 1);
            AMediaFormat_setInt32(f, "vendor.qti-ext-dec-picture-order.enable", 1);
            AMediaFormat_setInt32(f, "priority", 0);
            AMediaFormat_setFloat(f, "operating-rate", 120.0f);
        }
        media_status_t s = AMediaCodec_configure(codec, f, surface_, nullptr, 0);
        AMediaFormat_delete(f);
        if (s == AMEDIA_OK) s = AMediaCodec_start(codec);
        if (s != AMEDIA_OK) {
            AMediaCodec_delete(codec);
            return nullptr;
        }
        return codec;
    }

    void read_format() {
        AMediaFormat *f = AMediaCodec_getOutputFormat(codec_);
        if (!f) return;
        int32_t v;
        if (AMediaFormat_getInt32(f, AMEDIAFORMAT_KEY_WIDTH, &v) && v > 0) src_width_ = v;
        if (AMediaFormat_getInt32(f, AMEDIAFORMAT_KEY_HEIGHT, &v) && v > 0) src_height_ = v;
        int32_t color_format = 0;
        AMediaFormat_getInt32(f, AMEDIAFORMAT_KEY_COLOR_FORMAT, &color_format);
        src_planar_ = color_format == kColorFormatYuv420Planar;
        src_p010_ = color_format == kColorFormatYuvP010;
        const int32_t min_stride = src_width_ * (src_p010_ ? 2 : 1);
        src_stride_ = AMediaFormat_getInt32(f, "stride", &v) && v >= min_stride ? v : min_stride;
        src_rows_ = AMediaFormat_getInt32(f, "slice-height", &v) && v >= src_height_ ? v : src_height_;
        LOG("decoder output %dx%d stride %d rows %d %s", src_width_, src_height_, src_stride_, src_rows_,
            src_p010_ ? "P010" : (src_planar_ ? "planar" : "semi-planar"));
        AMediaFormat_delete(f);
    }

    static bool sync_capture(int fd, DmaBufSync &sync) {
        int result;
        do {
            result = ioctl(fd, kDmaBufIoctlSync, &sync);
        } while (result < 0 && (errno == EINTR || errno == EAGAIN));
        return result == 0;
    }

    void release_surface() {
        if (planes_.hits || planes_.misses)
            LOG("YUV plane layout hits=%u misses=%u",planes_.hits,planes_.misses);
        planes_={};
        if ((reader_ || pool.reader) && !decoder_p010(config_.codec)) LOG("NV12 lease capacity=%u borrowed=%d", nv12_capacity_, int(borrowed_.load()));
        if (reader_ || pool.reader) LOG("VA transfers keep=%u busy=%u limit=%u layout=%u",
            transfer_reason_.keep,transfer_reason_.busy,transfer_reason_.limit,transfer_reason_.layout);
        transfer_reason_={};
        raw_started_=false;
        for (uint32_t i=0; i<VDEC_MAX_SURFACES; ++i) release_raw(i);
        if (direct_frames_ || transferred_frames_) {
            LOG("%s output summary direct=%llu transferred=%llu held=%u",
                decoder_p010(config_.codec) ? "P010" : "NV12",
                static_cast<unsigned long long>(direct_frames_),
                static_cast<unsigned long long>(transferred_frames_), held_images_);
            direct_frames_ = 0;
            transferred_frames_ = 0;
        }
        gpu_.reset();
        pool.reset();
        if (reader_) AImageReader_delete(reader_);
        reader_ = nullptr;
        surface_ = nullptr;
        surface_confirmed_ = false;
    }

    void open_p010_surface(const vdec_config &config, uint64_t extra_usage) {
        if (AImageReader_newWithUsage(config.width, config.height, kColorFormatYuvP010,
                AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN | extra_usage, 16, &reader_) == AMEDIA_OK &&
            AImageReader_getWindow(reader_, &surface_) == AMEDIA_OK && surface_) {
            codec_ = create(config, false);
        }
    }

    bool write_surface(AHardwareBuffer *buffer, unsigned width, unsigned height, const Capture &capture) {
        if (gpu_ && gpu_->write(buffer, capture.fd, width, height, config_.stride, config_.rows))
            return true;
        if (!decoder_p010(config_.codec) || (capture.fenced_token && !capture.cpu_write)) return false;
        if (gpu_) {
            LOG("Mali P010 transfer unavailable, using CPU copy");
            gpu_.reset();
        }
        return copy_p010_surface(buffer, width, height, capture);
    }

    bool receive_surface(ssize_t index, const AMediaCodecBufferInfo &info, Capture &capture, bool keep_backing) {
        if (AMediaCodec_releaseOutputBuffer(codec_, (size_t)index, true) != AMEDIA_OK)
            return false;
        AImage *image = nullptr;
        AHardwareBuffer *buffer = nullptr;
        jobject frame=pool.reader?pool.get(info.presentationTimeUs,&buffer):nullptr;
        if (!pool.reader) for (int attempt = 0; attempt < 100; ++attempt) {
            const auto status = AImageReader_acquireNextImage(reader_, &image);
            if (status == AMEDIA_OK) break;
            if (status != AMEDIA_IMGREADER_NO_BUFFER_AVAILABLE) return false;
            usleep(200);
        }
        if (!image && !frame) return false;
        AImageCropRect crop{};
        int64_t timestamp = 0;
        if(frame) { crop.right=config_.width; crop.bottom=config_.height; }
        const bool valid = (frame ? buffer!=nullptr : (AImage_getHardwareBuffer(image, &buffer) == AMEDIA_OK &&
            AImage_getTimestamp(image, &timestamp) == AMEDIA_OK &&
            timestamp / 1000 == info.presentationTimeUs &&
            AImage_getCropRect(image, &crop) == AMEDIA_OK && !crop.left && !crop.top &&
            crop.right > 0 && crop.bottom > 0)) &&
            capture.size >= (size_t)config_.stride * config_.rows * 3 / 2;
        // Keep decoder output buffers available when the VA client retains reference surfaces.
        // Frames above this budget use the existing copy path and immediately return the AImage.
        const bool p010 = decoder_p010(config_.codec);
        // The P010 reader has 16 slots. Small surfaces can retain eight
        // references while leaving half the reader available for transfers.
        // Keep the original cap for larger allocations.
        constexpr uint64_t hdPlaneBytes = 1920u * 1088u * 2u;
        const bool largeP010 = p010 && uint64_t(config_.stride) * config_.rows > hdPlaneBytes;
        unsigned lease_limit = largeP010 ? kP010DirectLeaseLimit : kNv12DirectLeaseLimit;
        if (!p010 && borrowed_.load(std::memory_order_relaxed)) lease_limit = nv12_capacity_;
        // VA clients can request a coded surface larger than the decoder's visible crop.
        // A raw lease must cover that surface, including any coded padding.
        const bool covers_surface = crop.right >= static_cast<int32_t>(config_.width) &&
                                    crop.bottom >= static_cast<int32_t>(config_.height);
        if (valid && covers_surface && !keep_backing && held_images_ < lease_limit && !capture.image) {
            LinearYuvLayout layout{};
            const int fd=linear_yuv_dmabuf(buffer,crop.right,crop.bottom,p010,layout,planes_);
            if (fd>=0 && gpu_ && gpu_->can_sample_linear_yuv(
                    crop.right,crop.bottom,layout.stride,layout.uv_offset,layout.size)) {
                capture.image=frame?(void*)frame:(void*)image;
                capture.raw_fd=fd;
                capture.layout=layout;
                publish_image(fd,capture.image,buffer,layout,crop.right,crop.bottom,p010,borrowed_);
                ++held_images_;
                ++direct_frames_;
                if (!raw_started_) {
                    LOG("%s gralloc direct %dx%d stride=%u offset=%u size=%u",
                        p010 ? "P010" : "NV12",crop.right,crop.bottom,layout.stride,layout.uv_offset,layout.size);
                    raw_started_=true;
                }
                return true;
            }
        }
        const bool copied=valid && write_surface(buffer,crop.right,crop.bottom,capture);
        if(frame) pool.put(frame,-1); else AImage_delete(image);
        if (copied) {
            ++transferred_frames_;
            if (keep_backing) ++transfer_reason_.keep;
            else if (capture.image) ++transfer_reason_.busy;
            else if (held_images_ >= lease_limit) ++transfer_reason_.limit;
            else ++transfer_reason_.layout;
        }
        return copied;
    }

    static void copy_p010_row(uint8_t *dest, const uint8_t *src, size_t bytes) {
#if defined(__aarch64__)
        // The decoder maps these planes for CPU reads. Load four vectors per
        // iteration with non-temporal hints to avoid polluting the CPU cache.
        if (((reinterpret_cast<uintptr_t>(src) | reinterpret_cast<uintptr_t>(dest)) & 15) == 0) {
            while (bytes >= 64) {
                asm volatile(
                    "ldnp q0, q1, [%[src]]\n\t"
                    "ldnp q2, q3, [%[src], #32]\n\t"
                    "stp q0, q1, [%[dst]]\n\t"
                    "stp q2, q3, [%[dst], #32]"
                    :
                    : [src] "r"(src), [dst] "r"(dest)
                    : "v0", "v1", "v2", "v3", "memory");
                src += 64;
                dest += 64;
                bytes -= 64;
            }
        }
#endif
        if (bytes) memcpy(dest, src, bytes);
    }

    bool copy_p010_surface(AHardwareBuffer *buffer, unsigned width, unsigned height, const Capture &cap) {
        if ((width | height) & 1 || width * 2 > config_.stride || height > config_.rows)
            return false;
        AHardwareBuffer_Planes planes{};
        ATrace_beginSection("ASL P010 lock");
        const int lock_status = AHardwareBuffer_lockPlanes(
            buffer, AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN, -1, nullptr, &planes);
        ATrace_endSection();
        if (lock_status) return false;

        bool copied = false;
        DmaBufSync sync = {kDmaBufSyncStart | kDmaBufSyncWrite};
        if (planes.planeCount == 3 && planes.planes[0].data && planes.planes[1].data &&
            planes.planes[0].pixelStride == 2 && planes.planes[1].pixelStride == 4 &&
            planes.planes[2].pixelStride == 4 &&
            static_cast<uint8_t *>(planes.planes[1].data) + 2 == planes.planes[2].data &&
            planes.planes[0].rowStride >= width * 2 && planes.planes[1].rowStride >= width * 2) {
            ATrace_beginSection("ASL P010 sync start");
            const bool writable = cap.cpu_write || sync_capture(cap.fd, sync);
            ATrace_endSection();
            if (!writable) {
                AHardwareBuffer_unlock(buffer, nullptr);
                return false;
            }
            ATrace_beginSection("ASL P010 copy");
            for (unsigned plane = 0; plane < 2; ++plane) {
                const auto &src = planes.planes[plane];
                auto *dest = cap.data + (plane ? (size_t)config_.stride * config_.rows : 0);
                for (unsigned row = 0; row < (plane ? height / 2 : height); ++row)
                    copy_p010_row(dest + (size_t)row * config_.stride,
                           static_cast<const uint8_t *>(src.data) + (size_t)row * src.rowStride, width * 2);
            }
            ATrace_endSection();
            sync.flags = kDmaBufSyncEnd | kDmaBufSyncWrite;
            ATrace_beginSection("ASL P010 sync end");
            copied = cap.cpu_write || sync_capture(cap.fd, sync);
            ATrace_endSection();
        }
        ATrace_beginSection("ASL P010 unlock");
        const int unlock_status = AHardwareBuffer_unlock(buffer, nullptr);
        ATrace_endSection();
        return unlock_status == 0 && copied;
    }

    bool copy(const uint8_t *src, size_t size, const Capture &cap) {
        if (src_p010_ != (decoder_p010(config_.codec))) return false;
        const uint32_t bytes_per_sample = src_p010_ ? 2 : 1;
        size_t luma = (size_t)src_stride_ * src_rows_;
        size_t chroma = src_planar_ ? 2 * (size_t)(src_stride_ / 2) * (src_rows_ / 2) : (size_t)src_stride_ * (src_rows_ / 2);
        if (size < luma + chroma) return false;
        uint32_t w = std::min<uint32_t>((uint32_t)src_width_, config_.stride / bytes_per_sample);
        uint32_t h = std::min<uint32_t>((uint32_t)src_height_, config_.rows);
        if ((size_t)config_.stride * config_.rows * 3 / 2 > cap.size) return false;
        DmaBufSync sync = {kDmaBufSyncStart | kDmaBufSyncWrite};
        if (!cap.cpu_write && !sync_capture(cap.fd, sync)) return false;
        uint8_t *y = cap.data, *uv = cap.data + (size_t)config_.stride * config_.rows;
        for (uint32_t row = 0; row < h; row++)
            memcpy(y + (size_t)row * config_.stride, src + (size_t)row * src_stride_, w * bytes_per_sample);
        const uint8_t *su = src + luma;
        for (uint32_t row = 0; row < h / 2; row++) {
            uint8_t *d = uv + (size_t)row * config_.stride;
            if (!src_planar_) {
                memcpy(d, su + (size_t)row * src_stride_, (w & ~1u) * bytes_per_sample);
                continue;
            }
            const uint8_t *u = su + (size_t)row * (src_stride_ / 2);
            const uint8_t *vv = su + (size_t)(src_stride_ / 2) * (src_rows_ / 2) + (size_t)row * (src_stride_ / 2);
            for (uint32_t x = 0; x < w / 2; x++) {
                d[2 * x] = u[x];
                d[2 * x + 1] = vv[x];
            }
        }
        sync.flags = kDmaBufSyncEnd | kDmaBufSyncWrite;
        return cap.cpu_write || sync_capture(cap.fd, sync);
    }

    AMediaCodec *codec_ = nullptr;
    vdec_config config_ = {};
    const uint8_t *bitstream_ = nullptr;
    size_t bitstream_size_ = 0;
    SurfaceFailures &surface_failed_;
    std::unique_ptr<GpuYuvTransfer> gpu_;
    AImageReader *reader_ = nullptr;
    ANativeWindow *surface_ = nullptr;
    bool surface_confirmed_ = false;
    uint64_t direct_frames_ = 0;
    uint64_t transferred_frames_ = 0;
    Capture captures_[VDEC_MAX_SURFACES];
    ssize_t pending_output_ = -1;
    AMediaCodecBufferInfo pending_info_{};
    int32_t src_width_ = 0, src_height_ = 0, src_stride_ = 0, src_rows_ = 0;
    bool src_planar_ = false;
    bool src_p010_ = false;
    bool shown_ = false;
    bool eos_ = false;
};

#include "encoder_input.h"
#include "borrowed_input.h"

class Session {
public:
    Session(int fd, SurfaceFailures &surface_failed) : fd_(fd), decoder_(surface_failed) {}
    ~Session() {
        release();
        close(fd_);
    }

    bool complete_one() {
        uint32_t bytes=0;
        bool key=false;
        if (!borrowed_->finish(&bytes,&key)) return false;
        pending_.pop_front();
        reply(0,bytes,key);
        return true;
    }
    void run() {
        for (;;) {
            if (!pending_.empty()) {
                pollfd events[]={{borrowed_->completion_fd(),POLLIN,0},{fd_,POLLIN,0}};
                int rc=poll(events,2,2000);
                if (rc<0 && errno==EINTR) continue;
                if (rc<=0) return;
                if (events[0].revents) {
                    if (!complete_one()) return;
                    continue;
                }
            }
            uint8_t buf[sizeof(vdec_receive_pending)];
            int fds[VENC_MAX_BUFFERS * 2];
            int nfds = 0;
            ssize_t n = receive(buf, sizeof buf, fds, &nfds);
            if (n <= 0) return;
            uint32_t type;
            memcpy(&type, buf, sizeof type);
            if (!pending_.empty() && type!=VENC_FRAME_PIPELINE) {
                while (!pending_.empty()) if (!complete_one()) {
                    for (int i=0;i<nfds;i++) close(fds[i]);
                    return;
                }
            }
            if ((type == VENC_CONFIG_VA || type == VENC_CONFIG_VA_SURFACE || type == VENC_CONFIG_VA_BORROW) && n == (ssize_t)sizeof(venc_va_config)) {
                venc_va_config request;
                memcpy(&request, buf, sizeof request);
                bool surface = type != VENC_CONFIG_VA;
                request.config.type = VENC_CONFIG_VA;
                bool ok = request.component[0] && !request.component[sizeof(request.component)-1] &&
                    (request.config.codec == VENC_H264 || request.config.codec == VENC_HEVC) &&
                    request.config.inputs == 0 && request.config.outputs == 1 &&
                    configure(request.config, fds, nfds, request.component, surface, type==VENC_CONFIG_VA_BORROW);
                for (int i = 0; i < nfds; i++) close(fds[i]);
                reply(ok ? 0 : -1, 0, false);
            } else if (type == VENC_CONFIG && n == (ssize_t)sizeof(venc_config)) {
                venc_config c;
                memcpy(&c, buf, sizeof c);
                bool ok = configure(c, fds, nfds);
                for (int i = 0; i < nfds; i++) close(fds[i]);
                reply(ok ? 0 : -1, 0, false);
            } else if ((type == VENC_FRAME_DMABUF || type == VENC_FRAME_PIPELINE) && n == sizeof(venc_dmabuf)) {
                venc_dmabuf frame;
                memcpy(&frame, buf, sizeof frame);
                uint32_t bytes = 0;
                bool key = false;
                bool piped=type==VENC_FRAME_PIPELINE;
                bool ok=nfds==1 && !outputs_.empty();
                Mapping saved{};
                if (piped && ok) {
                    saved=outputs_[0];
                    const unsigned slot=frame.frame.output;
                    ok=slot<VENC_PIPE_DEPTH && saved.size%VENC_PIPE_DEPTH==0 &&
                       pending_.size()<VENC_PIPE_DEPTH;
                    if (ok) {
                        size_t size=saved.size/VENC_PIPE_DEPTH;
                        outputs_[0]={saved.data+slot*size,size};
                        frame.frame.output=0;
                    }
                }
                ok=ok && encode_dmabuf(frame,fds[0],&bytes,&key);
                if (saved.data) outputs_[0]=saved;
                for (int i=0;i<nfds;i++) close(fds[i]);
                if (!ok && !pending_.empty()) return;
                if (!ok || bytes) reply(ok?0:-1,bytes,key);
            } else if (type == VENC_FRAME && n == (ssize_t)sizeof(venc_frame)) {
                venc_frame f;
                memcpy(&f, buf, sizeof f);
                uint32_t bytes = 0;
                bool key = false;
                bool ok = encode(f, &bytes, &key);
                reply(ok ? 0 : -1, bytes, key);
            } else if (type == VENC_TOUCH && n == (ssize_t)sizeof(venc_touch)) {
                venc_touch t;
                memcpy(&t, buf, sizeof t);
                touch(t);
                for (int i = 0; i < nfds; i++) close(fds[i]);
            } else if (type == VENC_BITRATE && n == (ssize_t)sizeof(venc_bitrate)) {
                venc_bitrate b;
                memcpy(&b, buf, sizeof b);
                set_bitrate(b.bitrate);
                for (int i = 0; i < nfds; i++) close(fds[i]);
            } else if ((type == VDEC_CONFIG || type == VDEC_CONFIG_SURFACE) && n == (ssize_t)sizeof(vdec_config)) {
                vdec_config c;
                memcpy(&c, buf, sizeof c);
                bool ok = nfds == 1 && decoder_.configure(c, fds[0]);
                for (int i = 0; i < nfds; i++) close(fds[i]);
                decoded(ok ? 0 : -1, false);
            } else if (type == VDEC_CAPTURE && n == (ssize_t)sizeof(vdec_capture)) {
                vdec_capture c;
                memcpy(&c, buf, sizeof c);
                if (nfds == 1 && c.size) decoder_.capture(c, fds[0]);
                else if (!nfds && !c.size) decoder_.release_capture(c.index);
                else for (int i = 0; i < nfds; i++) close(fds[i]);
            } else if (type == VDEC_PACKET && n == (ssize_t)sizeof(vdec_packet)) {
                vdec_packet p;
                memcpy(&p, buf, sizeof p);
                bool frame = false;
                bool ok = decoder_.decode(p, &frame);
                for (int i = 0; i < nfds; i++) close(fds[i]);
                decoded(ok ? 0 : -1, frame);
            } else if (nfds == 0 && type == VDEC_CHECK_FENCES && n == (ssize_t)sizeof(vdec_receive)) {
                vdec_receive query;
                memcpy(&query, buf, sizeof query);
                send_event({VDEC_EVENT, decoder_.supports_capture_fence(query.capture) ? 0 : 1, 0, 0, 0});
            } else if (nfds == 0 && (type == VDEC_SUBMIT || type == VDEC_SUBMIT_FENCED) && n == (ssize_t)sizeof(vdec_packet)) {
                vdec_packet p;
                memcpy(&p, buf, sizeof p);
                send_event({VDEC_EVENT, decoder_.submit(p), 0, 0, 0});
            } else if (nfds == 0 && type == VDEC_RECEIVE && n == (ssize_t)sizeof(vdec_receive)) {
                vdec_receive request;
                memcpy(&request, buf, sizeof request);
                send_event(decoder_.receive(request.capture));
            } else if (nfds == 0 && (type == VDEC_RECEIVE_PENDING || type == VDEC_TRY_RECEIVE_PENDING) && n == (ssize_t)sizeof(vdec_receive_pending)) {
                vdec_receive_pending request;
                memcpy(&request, buf, sizeof request);
                ssize_t deferred_release = -1;
                const auto event = decoder_.receive_pending(request, &deferred_release);
                // The client reads the independent capture buffer. It can prepare
                // its next request while this thread returns the codec buffer.
                ATrace_beginSection("ASL decode output reply");
                send_event(event);
                ATrace_endSection();
                decoder_.release_output(deferred_release);
            } else if (nfds == 0 && (type == VDEC_RAW_GET || type == VDEC_RAW_RELEASE) &&
                       n == (ssize_t)sizeof(vdec_receive)) {
                vdec_receive request;
                memcpy(&request,buf,sizeof request);
                if (type==VDEC_RAW_RELEASE) decoder_.release_raw(request.capture);
                else {
                    int fd=decoder_.raw_fd(request.capture);
                    auto layout=decoder_.raw_layout(request.capture);
                    iovec iov{&layout,sizeof(layout)};
                    alignas(cmsghdr) char control[CMSG_SPACE(sizeof(int))]{};
                    msghdr msg{};
                    msg.msg_iov=&iov; msg.msg_iovlen=1;
                    if (fd>=0) {
                        msg.msg_control=control; msg.msg_controllen=sizeof(control);
                        auto *header=CMSG_FIRSTHDR(&msg);
                        header->cmsg_level=SOL_SOCKET; header->cmsg_type=SCM_RIGHTS;
                        header->cmsg_len=CMSG_LEN(sizeof(int));
                        memcpy(CMSG_DATA(header),&fd,sizeof(fd));
                    }
                    sendmsg(fd_,&msg,MSG_NOSIGNAL);
                }
            } else if (nfds == 0 && type == VDEC_PEEK && n == (ssize_t)sizeof(uint32_t)) {
                send_event(decoder_.receive(0, true));
            } else if (nfds == 0 && n == (ssize_t)sizeof(uint32_t) &&
                       (type == VDEC_DRAIN || type == VDEC_FLUSH)) {
                send_event({VDEC_EVENT, type == VDEC_DRAIN ? decoder_.drain() : decoder_.flush(), 0, 0, 0});
            } else {
                LOG("unexpected message %u of %zd bytes; closing", type, n);
                for (int i = 0; i < nfds; i++) close(fds[i]);
                return;
            }
        }
    }

private:
    void send_event(const vdec_event &event) {
        send(fd_, &event, sizeof event, MSG_NOSIGNAL);
    }

    ssize_t receive(uint8_t *buf, size_t len, int *fds, int *nfds) {
        char control[CMSG_SPACE(sizeof(int) * VENC_MAX_BUFFERS * 2)];
        iovec iov = {buf, len};
        msghdr m = {};
        m.msg_iov = &iov;
        m.msg_iovlen = 1;
        m.msg_control = control;
        m.msg_controllen = sizeof control;
        ssize_t n = recvmsg(fd_, &m, MSG_CMSG_CLOEXEC);
        for (cmsghdr *c = CMSG_FIRSTHDR(&m); n > 0 && c; c = CMSG_NXTHDR(&m, c)) {
            if (c->cmsg_level != SOL_SOCKET || c->cmsg_type != SCM_RIGHTS) continue;
            int count = (int)((c->cmsg_len - CMSG_LEN(0)) / sizeof(int));
            memcpy(fds, CMSG_DATA(c), sizeof(int) * std::min(count, VENC_MAX_BUFFERS * 2));
            *nfds = std::min(count, VENC_MAX_BUFFERS * 2);
        }
        return n;
    }

    void reply(int32_t status, uint32_t bytes, bool key) {
        venc_done d = {VENC_DONE, status, bytes, key ? 1u : 0u};
        send(fd_, &d, sizeof d, MSG_NOSIGNAL);
    }

    void decoded(int32_t status, bool frame) {
        vdec_result r = {VDEC_RESULT, status, frame ? 1u : 0u};
        send(fd_, &r, sizeof r, MSG_NOSIGNAL);
    }

    void release() {
        borrowed_.reset();
        pending_.clear();
        try_borrow_=false;
        decoder_.release();
        surface_input_.reset();
        if (codec_) {
            media_status_t stopped = AMediaCodec_stop(codec_);
            media_status_t deleted = AMediaCodec_delete(codec_);
            LOG("encoder release frames=%u returned=%u stop=%d delete=%d", frames_, returned_, stopped, deleted);
            LOG("encoder DMA-BUF inputs unmapped=%u", unmapped_inputs_);
            frames_ = returned_ = unmapped_inputs_ = 0;
            codec_ = nullptr;
        }
        unsigned unmapped = 0;
        for (auto &m : inputs_) unmapped += munmap(m.data, m.size) == 0;
        for (auto &m : outputs_) unmapped += munmap(m.data, m.size) == 0;
        if (!inputs_.empty() || !outputs_.empty())
            LOG("encoder unmapped %u/%zu", unmapped, inputs_.size()+outputs_.size());
        inputs_.clear();
        outputs_.clear();
        header_.clear();
    }

    static bool is_p010(const venc_config &c) {
        return c.type == VENC_CONFIG_VA && c.codec == VENC_HEVC && c.profile == 2;
    }

    AMediaCodec *create(const venc_config &c, bool with_profile, const char *component, bool surface=false) {
        const char *mime = c.codec == VENC_HEVC ? "video/hevc" : "video/avc";
        AMediaCodec *codec = component ? AMediaCodec_createCodecByName(component) : AMediaCodec_createEncoderByType(mime);
        if (!codec) return nullptr;
        float fps = c.fps_num ? (float)c.fps_den / (float)c.fps_num : 60.0f;
        AMediaFormat *f = AMediaFormat_new();
        AMediaFormat_setString(f, AMEDIAFORMAT_KEY_MIME, mime);
        AMediaFormat_setInt32(f, AMEDIAFORMAT_KEY_WIDTH, (int32_t)c.width);
        AMediaFormat_setInt32(f, AMEDIAFORMAT_KEY_HEIGHT, (int32_t)c.height);
        AMediaFormat_setInt32(f, AMEDIAFORMAT_KEY_COLOR_FORMAT, surface ? 0x7f000789 : is_p010(c) ? kColorFormatYuvP010 : kColorFormatYuv420SemiPlanar);
        AMediaFormat_setInt32(f, AMEDIAFORMAT_KEY_BIT_RATE, (int32_t)std::max(c.bitrate, 500000u));
        AMediaFormat_setInt32(f, "bitrate-mode", c.vbr ? 1 : 2);
        AMediaFormat_setFloat(f, AMEDIAFORMAT_KEY_FRAME_RATE, fps);
        AMediaFormat_setFloat(f, "operating-rate", fps);
        AMediaFormat_setInt32(f, "priority", 0);
        AMediaFormat_setInt32(f, "latency", 1);
        AMediaFormat_setInt32(f, "max-bframes", 0);
        AMediaFormat_setInt32(f, "prepend-sps-pps-to-idr-frames", 1);
        float gop_seconds = c.gop && c.gop < 0xffff ? (float)c.gop / fps : 3600.0f;
        AMediaFormat_setFloat(f, AMEDIAFORMAT_KEY_I_FRAME_INTERVAL, std::max(gop_seconds, 0.1f));
        if (with_profile) {
            int32_t profile = c.codec == VENC_HEVC ? (c.profile == 2 ? 2 : 1) : avc_profile(c.profile);
            if (profile) AMediaFormat_setInt32(f, "profile", profile);
        }
        media_status_t s = AMediaCodec_configure(codec, f, nullptr, nullptr, AMEDIACODEC_CONFIGURE_FLAG_ENCODE);
        AMediaFormat_delete(f);
        if (s==AMEDIA_OK && surface) {
            surface_input_=std::make_unique<EncoderInput>();
            if (!surface_input_->open(codec,c,is_p010(c))) s=AMEDIA_ERROR_UNSUPPORTED;
        }
        if (s == AMEDIA_OK) s = AMediaCodec_start(codec);
        if (s != AMEDIA_OK) {
            surface_input_.reset();
            AMediaCodec_delete(codec);
            return nullptr;
        }
        log_codec_name(codec, "encoding", mime, c.width, c.height);
        return codec;
    }

    bool configure(const venc_config &c, const int *fds, int nfds, const char *component = nullptr, bool surface=false, bool borrow=false) {
        release();
        if (c.inputs + c.outputs != (uint32_t)nfds || c.width < 64 || c.height < 64 || c.stride < c.width ||
            c.rows < c.height || (uint64_t)c.stride * c.rows * 3 / 2 > c.input_size) {
            LOG("bad config: %u+%u buffers for %d fds, %ux%u stride %u", c.inputs, c.outputs, nfds, c.width, c.height,
                c.stride);
            return false;
        }
        for (int i = 0; i < nfds; i++) {
            bool input = (uint32_t)i < c.inputs;
            size_t size = input ? c.input_size : c.output_size;
            void *p = mmap(nullptr, size, input ? PROT_READ : PROT_READ | PROT_WRITE, MAP_SHARED, fds[i], 0);
            if (p == MAP_FAILED) {
                LOG("could not map buffer %d: %s", i, strerror(errno));
                release();
                return false;
            }
            (input ? inputs_ : outputs_).push_back({(uint8_t *)p, size});
        }
        if (surface) {
            component_=component;
            if (borrow && c.fps_num && c.fps_den && borrowed_encoder_class) {
                config_=c;
                try_borrow_=true;
                return true;
            }
            codec_=create(c,true,component,true);
            LOG("VA encoder surface %s",codec_ ? "ready" : "fallback");
        }
        if (!codec_) codec_ = create(c, true, component);
        if (!codec_ && !component) codec_ = create(c, false, nullptr);
        if (!codec_) {
            LOG("no %s encoder for %ux%u", decoder_mime(c.codec), c.width, c.height);
            release();
            return false;
        }
        config_ = c;
        read_input_layout(c);
        return true;
    }

    void read_input_layout(const venc_config &c) {
        dst_stride_ = (int32_t)c.width * (is_p010(c) ? 2 : 1);
        dst_rows_ = (int32_t)c.height;
        using InputFormat = AMediaFormat *(*)(AMediaCodec *);
        static auto input_format = (InputFormat)dlsym(RTLD_DEFAULT, "AMediaCodec_getInputFormat");
        if (AMediaFormat *in = input_format ? input_format(codec_) : nullptr) {
            int32_t v;
            if (AMediaFormat_getInt32(in, "stride", &v) && v >= dst_stride_) dst_stride_ = v;
            if (AMediaFormat_getInt32(in, "slice-height", &v) && v >= (int32_t)c.height) dst_rows_ = v;
            AMediaFormat_delete(in);
        }
        LOG("%s %ux%u at %.2f fps, %u kbit/s %s, input stride %d rows %d", c.codec == VENC_H264 ? "H.264" : "HEVC",
            c.width, c.height, c.fps_num ? (double)c.fps_den / c.fps_num : 0.0, c.bitrate / 1000,
            c.vbr ? "VBR" : "CBR", dst_stride_, dst_rows_);
    }

    static void touch(const venc_touch &t) {
        using SendTouch = void (*)(int, int, int, int);
        static SendTouch send_touch = [] {
            void *wayland = dlopen("libdroiddeckwayland.so", RTLD_NOW | RTLD_NOLOAD);
            auto fn = wayland ? (SendTouch)dlsym(wayland, "droiddeck_wayland_send_touch") : nullptr;
            if (!fn) LOG("remote touch unavailable: %s", dlerror());
            return fn;
        }();
        if (!send_touch || t.action > VENC_TOUCH_UP) return;
        int x = (int)((uint64_t)std::min(t.x, 65535u) * (kTouchWidth - 1) / 65535);
        int y = (int)((uint64_t)std::min(t.y, 65535u) * (kTouchHeight - 1) / 65535);
        send_touch((int)t.action, kRemoteTouchId, x, y);
    }

    void set_bitrate(uint32_t bitrate) {
        if (!codec_) return;
        AMediaFormat *p = AMediaFormat_new();
        AMediaFormat_setInt32(p, "video-bitrate", (int32_t)std::max(bitrate, 500000u));
        AMediaCodec_setParameters(codec_, p);
        AMediaFormat_delete(p);
    }

    bool encode_dmabuf(const venc_dmabuf &in, int fd, uint32_t *bytes, bool *key) {
        const uint32_t w = config_.width * (is_p010(config_) ? 2 : 1);
        const uint32_t h = config_.height;
        struct stat st{};
        if ((!codec_ && !try_borrow_) || config_.type != VENC_CONFIG_VA || !h || (h & 1) || in.stride < w ||
            uint64_t(in.stride) * h > in.uv_offset ||
            in.uv_offset + uint64_t(in.stride) * (h / 2 - 1) + w > in.frame.bytes ||
            fstat(fd, &st) || st.st_size < in.frame.bytes) return false;
        if (try_borrow_) {
            if (in.frame.output>=outputs_.size()) return false;
            ImageRead read(st,in,config_,is_p010(config_));
            if (read.item && !borrowed_) {
                borrowed_=std::make_unique<BorrowedInput>();
                if (!borrowed_->open(config_,component_.c_str(),is_p010(config_))) borrowed_.reset();
            }
            pollfd ready{fd,POLLIN,0};
            int rc;
            do { rc=poll(&ready,1,1000); } while (rc<0 && errno==EINTR);
            if (rc<=0 || !(ready.revents&POLLIN)) return false;
            AHardwareBuffer *source=read.item ? read.item->buffer : nullptr;
            if (!source && borrowed_) {
                // Keep direct leases in flight. A scratch slot belongs to its
                // queued frame until both input return and output completion.
                for (;;) {
                    bool busy[2]{};
                    for (const auto &frame : pending_)
                        if (frame.scratch >= 0) busy[frame.scratch]=true;
                    if (!busy[0] || !busy[1]) {
                        read.scratch=busy[0] ? 1 : 0;
                        source=borrowed_->stage(fd,in,config_,is_p010(config_),read.scratch);
                        if (source || !busy[0]) break;
                    }
                    if (!complete_one()) return false;
                }
            }
            if (source && borrowed_ && borrowed_->write(source,in.frame,outputs_[in.frame.output])) {
                if (in.frame.type==VENC_FRAME_PIPELINE) {
                    pending_.push_back(std::move(read));
                    return true;
                }
                if (borrowed_->finish(bytes,key)) return true;
            }
            if (!pending_.empty()) return false;
            LOG("VA AHB fallback matched=%d",read.item!=nullptr);
            // Drain callbacks while the decoder is still pinned. Restart on an IDR.
            borrowed_.reset();
            try_borrow_=false;
            codec_=create(config_,true,component_.c_str(),true);
            if (!codec_) codec_=create(config_,true,component_.c_str());
            if (!codec_) return false;
            read_input_layout(config_);
        }
        if (surface_input_) {
            if (in.frame.output>=outputs_.size()) return false;
            if (in.frame.keyframe) request_sync();
            if (surface_input_->write(fd,in,config_,is_p010(config_)))
                return collect(in.frame,bytes,key);
            LOG("VA encoder surface transfer failed, restarting with byte buffers");
            surface_input_.reset();
            AMediaCodec_stop(codec_);
            AMediaCodec_delete(codec_);
            header_.clear();
            codec_=create(config_,true,component_.c_str());
            if (!codec_) return false;
            read_input_layout(config_);
        }
        void *src = mmap(nullptr, in.frame.bytes, PROT_READ, MAP_SHARED, fd, 0);
        if (src == MAP_FAILED) return false;
        dma_buf_sync sync{DMA_BUF_SYNC_START | DMA_BUF_SYNC_READ};
        bool ok = ioctl(fd, DMA_BUF_IOCTL_SYNC, &sync) == 0;
        if (ok) {
            ok = encode(in.frame, bytes, key, static_cast<const uint8_t *>(src), in.stride, in.uv_offset);
            sync.flags = DMA_BUF_SYNC_END | DMA_BUF_SYNC_READ;
            if (ioctl(fd, DMA_BUF_IOCTL_SYNC, &sync)) ok = false;
        }
        if (munmap(src, in.frame.bytes)) return false;
        ++unmapped_inputs_;
        return ok;
    }

    bool encode(const venc_frame &f, uint32_t *bytes, bool *key, const uint8_t *src = nullptr,
                uint32_t stride = 0, size_t uv_offset = 0) {
        if (!codec_ || f.output >= outputs_.size()) return false;
        if (!src) {
            if (f.input >= inputs_.size()) return false;
            src = inputs_[f.input].data;
            stride = config_.stride;
            uv_offset = (size_t)stride * config_.rows;
        }
        if (f.keyframe) request_sync();
        ssize_t in = AMediaCodec_dequeueInputBuffer(codec_, 100000);
        if (in < 0) return false;
        size_t capacity = 0;
        uint8_t *dst = AMediaCodec_getInputBuffer(codec_, (size_t)in, &capacity);
        size_t need = (size_t)dst_stride_ * dst_rows_ + (size_t)dst_stride_ * ((config_.height + 1) / 2);
        if (!dst || capacity < need) return false;
        const size_t row_bytes = config_.width * (is_p010(config_) ? 2 : 1);
        for (uint32_t y = 0; y < config_.height; y++)
            memcpy(dst + (size_t)y * dst_stride_, src + (size_t)y * stride, row_bytes);
        const uint8_t *src_uv = src + uv_offset;
        uint8_t *dst_uv = dst + (size_t)dst_stride_ * dst_rows_;
        for (uint32_t y = 0; y < (config_.height + 1) / 2; y++)
            memcpy(dst_uv + (size_t)y * dst_stride_, src_uv + (size_t)y * stride, row_bytes);
        if (AMediaCodec_queueInputBuffer(codec_, (size_t)in, 0, need, (uint64_t)std::max<int64_t>(f.pts_us, 0), 0) !=
            AMEDIA_OK)
            return false;
        return collect(f,bytes,key);
    }

    void request_sync() {
        AMediaFormat *p=AMediaFormat_new();
        AMediaFormat_setInt32(p,"request-sync",0);
        AMediaCodec_setParameters(codec_,p);
        AMediaFormat_delete(p);
    }

    bool collect(const venc_frame &f, uint32_t *bytes, bool *key) {
        ++frames_;
        Mapping &out = outputs_[f.output];
        for (int tries = 0; tries < 20; tries++) {
            AMediaCodecBufferInfo info;
            ssize_t o = AMediaCodec_dequeueOutputBuffer(codec_, &info, 20000);
            if (o == AMEDIACODEC_INFO_TRY_AGAIN_LATER || o == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED ||
                o == AMEDIACODEC_INFO_OUTPUT_BUFFERS_CHANGED)
                continue;
            if (o < 0) return false;
            size_t size = 0;
            uint8_t *data = AMediaCodec_getOutputBuffer(codec_, (size_t)o, &size);
            if (!data || info.offset < 0 || info.size <= 0 ||
                static_cast<size_t>(info.offset) > size ||
                static_cast<size_t>(info.size) > size - static_cast<size_t>(info.offset)) {
                AMediaCodec_releaseOutputBuffer(codec_, (size_t)o, false);
                return false;
            }
            const uint8_t *payload = data + info.offset;
            const size_t length = static_cast<size_t>(info.size);
            if (info.flags & kBufferFlagCodecConfig) {
                header_.assign(payload, payload + length);
                AMediaCodec_releaseOutputBuffer(codec_, (size_t)o, false);
                continue;
            }
            *key = (info.flags & kBufferFlagKeyFrame) != 0;
            bool prepend = *key && !header_.empty() &&
                           (length < header_.size() || memcmp(payload, header_.data(), header_.size()) != 0);
            size_t total = length + (prepend ? header_.size() : 0);
            bool fits = total <= out.size;
            if (fits) {
                if (prepend) memcpy(out.data, header_.data(), header_.size());
                memcpy(out.data + (prepend ? header_.size() : 0), payload, length);
                *bytes = (uint32_t)total;
            }
            if (AMediaCodec_releaseOutputBuffer(codec_, (size_t)o, false) != AMEDIA_OK) return false;
            ++returned_;
            return fits && (config_.type != VENC_CONFIG_VA || info.presentationTimeUs == f.pts_us);
        }
        return false;
    }

    int fd_;
    AMediaCodec *codec_ = nullptr;
    std::list<ImageRead> pending_;
    bool try_borrow_=false;
    std::unique_ptr<BorrowedInput> borrowed_;
    std::unique_ptr<EncoderInput> surface_input_;
    std::string component_;
    unsigned frames_ = 0, returned_ = 0, unmapped_inputs_ = 0;
    venc_config config_ = {};
    int32_t dst_stride_ = 0, dst_rows_ = 0;
    std::vector<Mapping> inputs_, outputs_;
    std::vector<uint8_t> header_;
    Decoder decoder_;
};

std::atomic<int> g_listener{-1};

void serve(int listener) {
    const auto surface_failed = std::make_shared<SurfaceFailures>();
    for (;;) {
        int fd = accept4(listener, nullptr, nullptr, SOCK_CLOEXEC);
        if (fd < 0) {
            if (errno == EINTR) continue;
            return;
        }
        std::thread([fd, surface_failed] {
            Session s(fd, *surface_failed);
            s.run();
        }).detach();
    }
}

}

extern "C" JNIEXPORT void JNICALL
Java_dev_asl_codec_BorrowedEncoder_notifyResult(JNIEnv *,jclass,jint fd,jint result) {
    while (send(fd,&result,sizeof result,MSG_NOSIGNAL)<0 && errno==EINTR) {}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_asl_codec_VideoCodecBridge_nativeStart(JNIEnv *env, jobject, jstring jpath) {
    if (g_listener.load() >= 0) return JNI_TRUE;
    static std::once_flag init_encoder;
    std::call_once(init_encoder,[env] {
        if (env->GetJavaVM(&encoder_vm)!=JNI_OK) return;
        pool_vm=encoder_vm;
        auto pool=env->FindClass("dev/asl/codec/PoolReader");
        if(pool) pool_class=(jclass)env->NewGlobalRef(pool);
        if(env->ExceptionCheck()) env->ExceptionClear();
        auto cls=env->FindClass("dev/asl/codec/EncoderSurface");
        if (cls) encoder_class=(jclass)env->NewGlobalRef(cls);
        if (env->ExceptionCheck()) env->ExceptionClear();
        cls=env->FindClass("dev/asl/codec/BorrowedEncoder");
        if (cls) borrowed_encoder_class=(jclass)env->NewGlobalRef(cls);
        if (env->ExceptionCheck()) env->ExceptionClear();
    });
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    sockaddr_un addr = {};
    addr.sun_family = AF_UNIX;
    bool fits = strlen(path) < sizeof addr.sun_path;
    if (fits) strcpy(addr.sun_path, path);
    int fd = fits ? socket(AF_UNIX, SOCK_SEQPACKET | SOCK_CLOEXEC, 0) : -1;
    if (fd >= 0) {
        unlink(path);
        if (bind(fd, (sockaddr *)&addr, sizeof addr) != 0 || listen(fd, 4) != 0) {
            LOG("could not listen on %s: %s", path, strerror(errno));
            close(fd);
            fd = -1;
        }
    }
    env->ReleaseStringUTFChars(jpath, path);
    if (fd < 0) return JNI_FALSE;
    g_listener.store(fd);
    std::thread(serve, fd).detach();
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_asl_codec_VideoCodecBridge_nativeStop(JNIEnv *, jobject) {
    int fd = g_listener.exchange(-1);
    if (fd >= 0) {
        shutdown(fd, SHUT_RDWR);
        close(fd);
    }
}
