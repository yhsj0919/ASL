#define _GNU_SOURCE
#include <pthread.h>
#include <poll.h>
#include <dlfcn.h>
#include <stdbool.h>
#include <va/va_backend.h>
#include <va/va_dec_hevc.h>
#include <va/va_dec_vp9.h>
#include <va/va_dec_av1.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include <linux/dma-buf.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <fcntl.h>
#include <stdio.h>
#include <sys/stat.h>

#include "va_h264.h"
#include "bitstream.h"
#include "va_export.h"
#include "venc_proto.h"

enum { MAX_SURFACES = VDEC_MAX_SURFACES, MAX_CONTEXTS = 8, MAX_BUFFERS = 256, PACKET_CAPACITY = 8 * 1024 * 1024 };
enum { SURFACE_FREE, SURFACE_IDLE, SURFACE_PENDING, SURFACE_READY, SURFACE_FAILED, SURFACE_REFERENCE_ONLY };
static const VAProfile profiles[] = {VAProfileH264ConstrainedBaseline, VAProfileH264Main, VAProfileH264High, VAProfileHEVCMain, VAProfileHEVCMain10, VAProfileVP9Profile0, VAProfileVP9Profile2, VAProfileAV1Profile0, VAProfileVVCMain10, VAProfileH264High10};
enum { AV1_MAIN10_CONFIG = sizeof(profiles)/sizeof(*profiles), AV1_AUTO_CONFIG, AVC_ENCODE_CONFIG, HEVC_ENCODE_CONFIG, HEVC10_ENCODE_CONFIG };

static VAConfigID encode_config(VAProfile p) {
    switch (p) {
    case VAProfileH264High: return AVC_ENCODE_CONFIG;
    case VAProfileHEVCMain: return HEVC_ENCODE_CONFIG;
    case VAProfileHEVCMain10: return HEVC10_ENCODE_CONFIG;
    default: return VA_INVALID_ID;
    }
}

static const char *encoder_name(VAProfile p) {
    switch (p) {
    case VAProfileH264High: return getenv("ASL_VA_AVC_ENCODER");
    case VAProfileHEVCMain: return getenv("ASL_VA_HEVC_ENCODER");
    case VAProfileHEVCMain10: return getenv("ASL_VA_HEVC10_ENCODER");
    default: return NULL;
    }
}

static const char *encoder_limits(VAProfile p) {
    return getenv(p==VAProfileH264High ? "ASL_VA_CAPS_AVC_ENC" :
        p==VAProfileHEVCMain10 ? "ASL_VA_CAPS_HEVC10_ENC" : "ASL_VA_CAPS_HEVC_ENC");
}

static bool encode_enabled(VAProfile p) {
    const char *name=encoder_name(p);
    return name && *name && encoder_limits(p) && getenv("DD_VENC_SOCKET");
}

static VAProfile config_profile(VAConfigID id) {
    if (id==AVC_ENCODE_CONFIG) return VAProfileH264High;
    if (id==HEVC_ENCODE_CONFIG) return VAProfileHEVCMain;
    if (id==HEVC10_ENCODE_CONFIG) return VAProfileHEVCMain10;
    return id>=AV1_MAIN10_CONFIG ? VAProfileAV1Profile0 : profiles[id];
}
static unsigned rt_format(VAProfile p) {
    return (p == VAProfileHEVCMain10 || p == VAProfileVP9Profile2 || p == VAProfileVVCMain10 || p == VAProfileH264High10) ? VA_RT_FORMAT_YUV420_10 : VA_RT_FORMAT_YUV420;
}
static unsigned config_rt_format(VAConfigID id) {
    if (id==AV1_AUTO_CONFIG) return VA_RT_FORMAT_YUV420|VA_RT_FORMAT_YUV420_10;
    return id==AV1_MAIN10_CONFIG ? VA_RT_FORMAT_YUV420_10 : rt_format(config_profile(id));
}
static unsigned pixel_format(unsigned rt) {
    return rt == VA_RT_FORMAT_YUV420_10 ? VA_FOURCC_P010 : VA_FOURCC_NV12;
}
static unsigned sample_bytes(unsigned rt) { return rt == VA_RT_FORMAT_YUV420_10 ? 2 : 1; }
size_t dmd_hevc_build_vps_nalu(const VAPictureParameterBufferHEVC *, VAProfile, unsigned char *, size_t);
size_t dmd_hevc_build_sps_nalu(const VAPictureParameterBufferHEVC *, VAProfile, unsigned char *, size_t);
size_t dmd_hevc_build_pps_nalu(const VAPictureParameterBufferHEVC *, unsigned char *, size_t);
int dmd_hevc_can_build(const VAPictureParameterBufferHEVC *);

struct surface {
    unsigned width, height, format;
    int state;
    unsigned owner, slot;
    int64_t token;
    unsigned generation;
    int raw_fd;
    bool keep_backing;
    bool capture_bound;
    bool fenced;
    bool av1_undisplayed;
    struct asl_nv12_surface allocation;
    struct asl_nv12_surface raw_allocation;
};
enum { ASL_HEVC_PARAMETER_BUFFER = 0x41534c01, ASL_AV1_OBU_BUFFER = 0x41534c02 };
unsigned vaASLHEVCParameterBufferV1(void) { return ASL_HEVC_PARAMETER_BUFFER; }

struct av1_reference_syntax {
    unsigned order_hint_bits, screen_tools, integer_mv;
    bool supported;
};

struct encode_job { VABufferID coded; VASurfaceID surface; };
struct encoder {
    struct encode_job jobs[VENC_PIPE_DEPTH];
    unsigned head,count;
    bool piped,broken,prefetch;
    struct venc_config cfg;
    int socket;
    unsigned char *output;
    VABufferID coded;
    bool key;
};
struct context {
    struct encoder *encoder;
    void *vvc_owner;
    asl_decoder *decoder;
    VAProfile profile;
    unsigned format;
    VASurfaceID surfaces[VDEC_MAX_SURFACES];
    struct asl_nv12_surface spare; // Only used by the serialized receive path.
    unsigned width, height;
    VASurfaceID target;
    int64_t sequence;
    struct asl_h264_access_unit unit;
    VAPictureParameterBufferH264 picture;
    VAPictureParameterBufferHEVC hevc_picture;
    int have_picture;
    bool fences_checked, fences_supported;
    bool av1_original_obus;
    bool av1_show_frame;
    struct av1_reference_syntax av1_reference_syntax;
    size_t av1_data_before_slices;
    unsigned hevc_parameters;
    int drain_requested;
    VAStatus drain_status;
    void *slices;
    size_t slice_count, slice_capacity;
    void *spare_slice;
    size_t spare_bytes;
    unsigned slice_allocations, slice_reuses;
};
struct buffer {
    unsigned owner, size, count, capacity;
    VABufferType type;
    void *data;
    int derived, fd, export_fd;
    unsigned exports, maps;
    size_t storage_bytes;
    VACodedBufferSegment segment;
};
struct driver {
    pthread_mutex_t mutex;
    pthread_cond_t pending;
    pthread_t receiver;
    bool use_fences, receiver_started, stopping;
    int trace_raw;
    bool trace_surface;
    struct surface surfaces[MAX_SURFACES];
    struct context contexts[MAX_CONTEXTS];
    struct buffer buffers[MAX_BUFFERS];
    VAImage images[MAX_BUFFERS];
};

static void trace_surface(struct driver *drv, const char *event, VASurfaceID id) {
    if (!drv->trace_surface || id>=MAX_SURFACES) return;
    const struct surface *s = &drv->surfaces[id];
    struct stat backing = {0};
    struct timespec now;
    int fd=s->raw_fd >= 0 ? s->raw_fd : s->allocation.fd;
    if (fd>=0) fstat(fd,&backing);
    clock_gettime(CLOCK_MONOTONIC, &now);
    fprintf(stderr, "ASL VA ns=%lld event=%s pid=%ld context=%u surface=%u token=%lld gen=%u inode=%llu retained=%d state=%d\n",
            (long long)now.tv_sec * 1000000000LL + now.tv_nsec, event, (long)getpid(),
            s->owner, id, (long long)s->token, s->generation,
            (unsigned long long)backing.st_ino, s->keep_backing, s->state);
}

/* libva callers can submit pictures while a filter downloads a preceding frame.
 * Nested VA operations share the same context and decoder socket. */
static void unlock_driver(pthread_mutex_t **lock) { pthread_mutex_unlock(*lock); }
#define LOCK_DRIVER()     pthread_mutex_t *lock __attribute__((cleanup(unlock_driver))) =         &((struct driver *)ctx->pDriverData)->mutex;     pthread_mutex_lock(lock)
static bool profile_enabled(VAProfile profile) {
    const char *option;
    switch (profile) {
    case VAProfileVVCMain10: {
        unsigned (*version)(void) = dlsym(RTLD_DEFAULT, "asl_vvc_bridge_version");
        if (!version || version() != 1) return false;
        option=getenv("ASL_VVC_VA_MAIN10");
        break;
    }
    case VAProfileH264High10:
        option=getenv("ASL_H264_VA_HIGH10");
        break;
    case VAProfileHEVCMain:
        option=getenv("ASL_HEVC_VA_MAIN");
        break;
    case VAProfileHEVCMain10:
        option=getenv("ASL_HEVC_VA_MAIN10");
        break;
    case VAProfileAV1Profile0:
        option=getenv("ASL_EXPERIMENTAL_AV1_VA");
        break;
    case VAProfileVP9Profile0:
        option=getenv("ASL_VP9_VA_PROFILE0");
        break;
    case VAProfileVP9Profile2:
        option=getenv("ASL_VP9_VA_PROFILE2");
        break;
    default:
        return true;
    }
    return option && !strcmp(option,"1");
}
static VAStatus query_profiles(VADriverContextP ctx, VAProfile *out, int *count) {
    (void)ctx;
    *count=0;
    for (size_t i=0;i<sizeof(profiles)/sizeof(*profiles);i++)
        if (profile_enabled(profiles[i]) || encode_enabled(profiles[i])) out[(*count)++]=profiles[i];
    return VA_STATUS_SUCCESS;
}
static bool valid_config(VAConfigID id) {
    if (id>=AVC_ENCODE_CONFIG) return id<=HEVC10_ENCODE_CONFIG && encode_enabled(config_profile(id));
    return id<=AV1_AUTO_CONFIG && profile_enabled(config_profile(id));
}
static int config_for(VAProfile profile) {
    for (VAConfigID i=0;i<sizeof(profiles)/sizeof(*profiles);i++)
        if (profiles[i]==profile && valid_config(i)) return i;
    return -1;
}
static VAStatus query_entries(VADriverContextP ctx, VAProfile p, VAEntrypoint *out, int *count) {
    (void)ctx;
    *count=0;
    if (config_for(p)>=0) out[(*count)++]=VAEntrypointVLD;
    if (encode_enabled(p)) out[(*count)++]=VAEntrypointEncSlice;
    return *count ? VA_STATUS_SUCCESS : VA_STATUS_ERROR_UNSUPPORTED_PROFILE;
}
struct decode_caps {
    unsigned min_w, min_h, max_w, max_h;
    const char *runs, *rates;
};

static bool cap_number(const char **cursor, unsigned *out, char delimiter) {
    const char *p=*cursor;
    unsigned value=0;
    if (*p<'0' || *p>'9') return false;
    do {
        value=value*10+(*p++-'0');
        if (value>UINT16_MAX) return false;
    } while (*p>='0' && *p<='9');
    if (delimiter && *p!=delimiter) return false;
    *out=value;
    *cursor=p+(delimiter!=0);
    return true;
}

static struct decode_caps codec_caps(VAProfile p, bool encoding) {
    const char *key;
    switch (p) {
    case VAProfileHEVCMain: case VAProfileHEVCMain10: key="ASL_VA_CAPS_HEVC"; break;
    case VAProfileVP9Profile0: case VAProfileVP9Profile2: key="ASL_VA_CAPS_VP9"; break;
    case VAProfileAV1Profile0: key="ASL_VA_CAPS_AV1"; break;
    case VAProfileVVCMain10: key="ASL_VA_CAPS_VVC"; break;
    default: key="ASL_VA_CAPS_AVC"; break;
    }
    const char *value=encoding ? encoder_limits(p) : getenv(key);
    struct decode_caps cap={0};
    if (value && cap_number(&value,&cap.min_w,',') && cap_number(&value,&cap.min_h,',') &&
        cap_number(&value,&cap.max_w,',') && cap_number(&value,&cap.max_h,';') &&
        cap.min_w && cap.min_h && cap.max_w>=cap.min_w && cap.max_h>=cap.min_h) {
        cap.runs=value;
        cap.rates=strchr(cap.runs,';');
        if (cap.rates) { cap.rates++; return cap; }
    }
    // Older hosts provide no decoder metadata. Keep their previous allocation envelope.
    return (struct decode_caps){16,16,4096,4096,NULL,NULL};
}

static struct decode_caps decode_caps(VAProfile p) { return codec_caps(p,false); }

static bool fits_codec(struct decode_caps c, unsigned w, unsigned h) {
    if (w<c.min_w || h<c.min_h || w>c.max_w || h>c.max_h) return false;
    if (!c.runs) return true;
    const char *p=c.runs;
    while (p<c.rates-1) {
        unsigned end, ceiling;
        if (!cap_number(&p,&end,':') || !cap_number(&p,&ceiling,0)) return false;
        if (w<=end) return h<=ceiling;
        if (*p++!=',') break;
    }
    return false;
}

// VA allocates surfaces before it knows the config. Check the union here and
// the specific width/height pair at context creation. Allow codec row padding.
static bool fits_storage(unsigned w, unsigned h, unsigned format) {
    if (!w || !h || w>UINT16_MAX || h>UINT16_MAX ||
        (uint64_t)((w*sample_bytes(format)+63)&~63u)*((h+15)&~15u)*3/2>UINT32_MAX) return false;
    for (unsigned i=0;i<=HEVC10_ENCODE_CONFIG;i++) {
        if (config_rt_format(i)!=format || !valid_config(i)) continue;
        struct decode_caps c=codec_caps(config_profile(i),i>=AVC_ENCODE_CONFIG);
        if (w<=((c.max_w+63)&~63u) && h<=((c.max_h+63)&~63u) &&
            fits_codec(c,w>c.min_w+63 ? w-63 : c.min_w,
                         h>c.min_h+63 ? h-63 : c.min_h)) return true;
    }
    return false;
}

static unsigned macroblocks_per_second(VAProfile profile) {
    const char *p=decode_caps(profile).rates;
    unsigned best=0;
    while (p && *p) {
        unsigned w,h,fps;
        if (!cap_number(&p,&w,'x') || !cap_number(&p,&h,'@') || !cap_number(&p,&fps,0)) break;
        uint64_t rate=(uint64_t)((w+15)/16)*((h+15)/16)*fps;
        if (rate>best && rate<=UINT32_MAX) best=rate;
        if (*p!=',') break;
        p++;
    }
    return best;
}

static VAStatus processing_rate(VADriverContextP ctx, VAConfigID id,
                                VAProcessingRateParameter *params, unsigned *rate) {
    (void)ctx;
    if (!valid_config(id)) return VA_STATUS_ERROR_INVALID_CONFIG;
    if (!params || !rate) return VA_STATUS_ERROR_INVALID_PARAMETER;
    if (id>=AVC_ENCODE_CONFIG) return VA_STATUS_ERROR_ATTR_NOT_SUPPORTED;
    *rate=macroblocks_per_second(config_profile(id));
    return *rate ? VA_STATUS_SUCCESS : VA_STATUS_ERROR_ATTR_NOT_SUPPORTED;
}

static VAStatus get_attrs(VADriverContextP ctx, VAProfile p, VAEntrypoint e, VAConfigAttrib *a, int count) {
    (void)ctx;
    if (e==VAEntrypointEncSlice && encode_enabled(p)) {
        struct decode_caps cap=codec_caps(p,true);
        for (int i=0;i<count;i++) {
            switch (a[i].type) {
            case VAConfigAttribRTFormat: a[i].value=rt_format(p); break;
            case VAConfigAttribRateControl: a[i].value=VA_RC_CBR; break;
            case VAConfigAttribEncMaxRefFrames:
            case VAConfigAttribEncMaxSlices: a[i].value=1; break;
            case VAConfigAttribEncPackedHeaders: a[i].value=0; break;
            case VAConfigAttribMaxPictureWidth: a[i].value=cap.max_w; break;
            case VAConfigAttribMaxPictureHeight: a[i].value=cap.max_h; break;
            default: a[i].value=VA_ATTRIB_NOT_SUPPORTED;
            }
        }
        return VA_STATUS_SUCCESS;
    }
    if (config_for(p)<0) return VA_STATUS_ERROR_UNSUPPORTED_PROFILE;
    if (e!=VAEntrypointVLD) return VA_STATUS_ERROR_UNSUPPORTED_ENTRYPOINT;
    for (int i=0;i<count;i++) {
        switch (a[i].type) {
                case VAConfigAttribRTFormat:
            a[i].value=p==VAProfileAV1Profile0 ? VA_RT_FORMAT_YUV420|VA_RT_FORMAT_YUV420_10 : rt_format(p);
            break;
        case VAConfigAttribMaxPictureWidth: a[i].value=decode_caps(p).max_w; break;
        case VAConfigAttribMaxPictureHeight: a[i].value=decode_caps(p).max_h; break;
        case VAConfigAttribProcessingRate: a[i].value=macroblocks_per_second(p) ? VA_PROCESSING_RATE_DECODE : VA_PROCESSING_RATE_NONE; break;
        default: a[i].value=VA_ATTRIB_NOT_SUPPORTED; break;
        }
    }
    return VA_STATUS_SUCCESS;
}
static VAStatus create_config(VADriverContextP ctx, VAProfile p, VAEntrypoint e, VAConfigAttrib *a, int count, VAConfigID *id) {
    (void)ctx;
    int config=config_for(p);
    if (e==VAEntrypointEncSlice && encode_enabled(p)) {
        for (int i=0;i<count;i++) {
            VAConfigAttrib attr={.type=a[i].type};
            get_attrs(ctx,p,e,&attr,1);
            if (attr.value==VA_ATTRIB_NOT_SUPPORTED || attr.value!=a[i].value)
                return VA_STATUS_ERROR_ATTR_NOT_SUPPORTED;
        }
        *id=encode_config(p);
        return VA_STATUS_SUCCESS;
    }
    if (config<0) return VA_STATUS_ERROR_UNSUPPORTED_PROFILE;
    if (e!=VAEntrypointVLD) return VA_STATUS_ERROR_UNSUPPORTED_ENTRYPOINT;
    for (int i=0;i<count;i++) {
        if (a[i].type!=VAConfigAttribRTFormat) return VA_STATUS_ERROR_ATTR_NOT_SUPPORTED;
        if (p==VAProfileAV1Profile0 && a[i].value==VA_RT_FORMAT_YUV420_10)
            config=AV1_MAIN10_CONFIG;
        else if (a[i].value!=rt_format(p))
            return VA_STATUS_ERROR_ATTR_NOT_SUPPORTED;
    }
    *id=p==VAProfileAV1Profile0 && !count ? AV1_AUTO_CONFIG : config;
    return VA_STATUS_SUCCESS;
}
static VAStatus destroy_config(VADriverContextP ctx, VAConfigID id) {
    (void)ctx;
    return valid_config(id) ? VA_STATUS_SUCCESS : VA_STATUS_ERROR_INVALID_CONFIG;
}
static VAStatus query_config(VADriverContextP ctx, VAConfigID id, VAProfile *p, VAEntrypoint *e, VAConfigAttrib *a, int *count) {
    (void)ctx;
    if (!valid_config(id)) return VA_STATUS_ERROR_INVALID_CONFIG;
    *p=config_profile(id); *e=id>=AVC_ENCODE_CONFIG ? VAEntrypointEncSlice : VAEntrypointVLD; *count=1;
    a[0]=(VAConfigAttrib){VAConfigAttribRTFormat,config_rt_format(id)};
    return VA_STATUS_SUCCESS;
}
static VAStatus query_surfaces(VADriverContextP ctx, VAConfigID id, VASurfaceAttrib *a, unsigned *count) {
    (void)ctx;
    if (!valid_config(id)) return VA_STATUS_ERROR_INVALID_CONFIG;
    struct decode_caps cap=codec_caps(config_profile(id),id>=AVC_ENCODE_CONFIG);
    const VASurfaceAttrib supported[] = {
        {VASurfaceAttribPixelFormat,VA_SURFACE_ATTRIB_GETTABLE|VA_SURFACE_ATTRIB_SETTABLE,
            {.type=VAGenericValueTypeInteger,.value.i=pixel_format(config_rt_format(id))}},
        {VASurfaceAttribMinWidth,VA_SURFACE_ATTRIB_GETTABLE,{.type=VAGenericValueTypeInteger,.value.i=cap.min_w}},
        {VASurfaceAttribMinHeight,VA_SURFACE_ATTRIB_GETTABLE,{.type=VAGenericValueTypeInteger,.value.i=cap.min_h}},
        {VASurfaceAttribMaxWidth,VA_SURFACE_ATTRIB_GETTABLE,{.type=VAGenericValueTypeInteger,.value.i=cap.max_w}},
        {VASurfaceAttribMaxHeight,VA_SURFACE_ATTRIB_GETTABLE,{.type=VAGenericValueTypeInteger,.value.i=cap.max_h}},
        {VASurfaceAttribPixelFormat,VA_SURFACE_ATTRIB_GETTABLE|VA_SURFACE_ATTRIB_SETTABLE,
            {.type=VAGenericValueTypeInteger,.value.i=VA_FOURCC_P010}},
    };
    unsigned n=sizeof(supported)/sizeof(*supported)-(id!=AV1_AUTO_CONFIG);
    if (a && *count<n) { *count=n; return VA_STATUS_ERROR_MAX_NUM_EXCEEDED; }
    if (a) memcpy(a,supported,n*sizeof(*a));
    *count=n;
    return VA_STATUS_SUCCESS;
}
// MediaCodec owns encoder reconstruction storage. Allocate a Linux backing
// only when a surface actually needs bytes, keeping its FD stable thereafter.
static int ensure_backing(struct surface *s) {
    if (s->allocation.fd>=0) return 0;
    // A caller can request a private backing between begin and end.
    // Any earlier binding to an unpublished spare no longer applies.
    s->capture_bound=false;
    unsigned stride=(s->width*sample_bytes(s->format)+63)&~63u;
    return asl_nv12_allocate(s->width,s->height,stride,(s->height+15)&~15u,&s->allocation);
}

static VAStatus create_surfaces(VADriverContextP ctx, unsigned format, unsigned w, unsigned h,
                                VASurfaceID *ids, unsigned count, VASurfaceAttrib *a, unsigned attrs) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    if (format!=VA_RT_FORMAT_YUV420 && format!=VA_RT_FORMAT_YUV420_10) return VA_STATUS_ERROR_UNSUPPORTED_RT_FORMAT;
    if (w<16 || h<16 || (w|h)&1 || !fits_storage(w,h,format)) return VA_STATUS_ERROR_INVALID_PARAMETER;
    for (unsigned i=0;i<attrs;i++) {
        if (a[i].value.type!=VAGenericValueTypeInteger ||
            !((a[i].type==VASurfaceAttribPixelFormat && (unsigned)a[i].value.value.i==pixel_format(format)) ||
              (a[i].type==VASurfaceAttribMemoryType && a[i].value.value.i==VA_SURFACE_ATTRIB_MEM_TYPE_VA) ||
              (a[i].type==VASurfaceAttribUsageHint &&
               !(a[i].value.value.i & ~(VA_SURFACE_ATTRIB_USAGE_HINT_DECODER |
                                        VA_SURFACE_ATTRIB_USAGE_HINT_DISPLAY |
                                        VA_SURFACE_ATTRIB_USAGE_HINT_EXPORT)))))
            return VA_STATUS_ERROR_ATTR_NOT_SUPPORTED;
    }
    unsigned n=0;
    for (unsigned i=0;i<MAX_SURFACES && n<count;i++)
        if (!drv->surfaces[i].state) {
            drv->surfaces[i]=(struct surface){.width=w,.height=h,.format=format,
                .state=SURFACE_IDLE,.raw_fd=-1,.allocation={.fd=-1}};
            ids[n++]=i;
        }
    if (n==count) return VA_STATUS_SUCCESS;
    while(n) {
        struct surface *s=&drv->surfaces[ids[--n]];
        if (s->raw_fd>=0) close(s->raw_fd);
        if (s->allocation.fd>=0) close(s->allocation.fd);
        s->state=SURFACE_FREE;
    }
    return VA_STATUS_ERROR_MAX_NUM_EXCEEDED;
}
static VAStatus create_legacy_surfaces(VADriverContextP ctx,int w,int h,int fmt,int n,VASurfaceID *ids) {
    if (w<0 || h<0 || n<0) return VA_STATUS_ERROR_INVALID_PARAMETER;
    return create_surfaces(ctx,fmt,w,h,ids,n,NULL,0);
}
// An encoder borrows the input across separate VA calls. Its decoder owner
// alone does not identify every reader, and more than one encoder may read it.
static void prefetch_decode(struct driver *drv,unsigned owner);
static bool encode_reply(int fd,struct venc_done *done);
// The socket is ordered, so waiting for a later coded buffer also completes
// earlier jobs. Each output region belongs to the guest until it copies it out.
static VAStatus finish_jobs(struct driver *drv,struct encoder *e,VABufferID coded,
                            VASurfaceID surface,uint64_t timeout) {
    unsigned n=0;
    for (unsigned i=0;i<e->count;i++) {
        struct encode_job j=e->jobs[(e->head+i)%VENC_PIPE_DEPTH];
        if ((coded==VA_INVALID_ID || coded==j.coded) &&
            (surface==VA_INVALID_ID || surface==j.surface)) n=i+1;
    }
    if (!n) return VA_STATUS_SUCCESS;
    struct timespec start;
    clock_gettime(CLOCK_MONOTONIC,&start);
    while (n--) {
        struct encode_job j=e->jobs[e->head];
        struct buffer *b=&drv->buffers[j.coded];
        struct venc_done done;
        trace_surface(drv,"job-wait",j.surface);
        // Never extend a timed wait or delay pickup of a completed job.
        if (e->prefetch && timeout==UINT64_MAX && coded==j.coded && e->count>1) {
            struct pollfd reply={e->socket,POLLIN,0};
            if (poll(&reply,1,0)==0) prefetch_decode(drv,drv->surfaces[j.surface].owner);
        }
        if (timeout!=UINT64_MAX) {
            struct timespec now;
            clock_gettime(CLOCK_MONOTONIC,&now);
            uint64_t used=(now.tv_sec-start.tv_sec)*INT64_C(1000000000)+now.tv_nsec-start.tv_nsec;
            uint64_t left=used>=timeout ? 0 : timeout-used;
            struct timespec ts={left/1000000000,left%1000000000};
            struct pollfd p={e->socket,POLLIN,0};
            int rc=ppoll(&p,1,&ts,NULL);
            if (!rc) return VA_STATUS_ERROR_TIMEDOUT;
            if (rc<0) return VA_STATUS_ERROR_OPERATION_FAILED;
        }
        if (!encode_reply(e->socket,&done) || !done.bytes || done.bytes>e->cfg.output_size ||
            done.bytes>b->storage_bytes) {
            close(e->socket);
            e->socket=-1;
            e->broken=true;
            e->count=0;
            return VA_STATUS_ERROR_ENCODING_ERROR;
        }
        memcpy(b->data,e->output+(size_t)e->head*e->cfg.output_size,done.bytes);
        b->segment=(VACodedBufferSegment){.size=done.bytes,.buf=b->data};
        trace_surface(drv,"encode-done",j.surface);
        e->head=(e->head+1)%VENC_PIPE_DEPTH;
        --e->count;
    }
    return VA_STATUS_SUCCESS;
}
static VAStatus finish_readers(struct driver *drv,VASurfaceID id,uint64_t timeout) {
    for (unsigned i=0;i<MAX_CONTEXTS;i++) {
        struct encoder *e=drv->contexts[i].encoder;
        if (!e || !e->count) continue;
        VAStatus status=finish_jobs(drv,e,VA_INVALID_ID,id,timeout);
        if (status) return status;
    }
    return VA_STATUS_SUCCESS;
}
static bool encoding_surface(const struct driver *drv, VASurfaceID id) {
    for (unsigned i=0;i<MAX_CONTEXTS;i++)
        if (drv->contexts[i].encoder && drv->contexts[i].target==id) return true;
    return false;
}

static VAStatus destroy_surfaces(VADriverContextP ctx, VASurfaceID *ids, int count) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    for (int i=0;i<count;i++) {
        if (ids[i]>=MAX_SURFACES || !drv->surfaces[ids[i]].state) return VA_STATUS_ERROR_INVALID_SURFACE;
        struct surface *s=&drv->surfaces[ids[i]];
        VAStatus wait=finish_readers(drv,ids[i],UINT64_MAX);
        if (wait) return wait;
        if (encoding_surface(drv,ids[i]) ||
            (s->owner && (s->state==SURFACE_PENDING || drv->contexts[s->owner-1].target==ids[i])))
            return VA_STATUS_ERROR_SURFACE_BUSY;
        for (int j=0;j<i;j++) if (ids[j]==ids[i]) return VA_STATUS_ERROR_INVALID_SURFACE;
    }
    for (int i=0;i<count;i++) {
        struct surface *s=&drv->surfaces[ids[i]];
        if (s->owner) {
            struct context *c=&drv->contexts[s->owner-1];
            if (asl_decoder_unbind_surface(c->decoder,s->slot)<0) return VA_STATUS_ERROR_OPERATION_FAILED;
            c->surfaces[s->slot]=0;
        }
        trace_surface(drv,"destroy",ids[i]);
        if (s->raw_fd>=0) close(s->raw_fd);
        if (s->allocation.fd>=0) close(s->allocation.fd);
        s->state=SURFACE_FREE;
    }
    return VA_STATUS_SUCCESS;
}
static struct context *find_context(struct driver *drv, VAContextID id) {
    return id < MAX_CONTEXTS && (drv->contexts[id].unit.data || drv->contexts[id].encoder) ? &drv->contexts[id] : NULL;
}
static VAStatus create_context(VADriverContextP ctx, VAConfigID config, int w, int h, int flags,
                               VASurfaceID *ids, int count, VAContextID *id) {
    LOCK_DRIVER();
    (void)flags;
    struct driver *drv=ctx->pDriverData;
    if (!valid_config(config)) return VA_STATUS_ERROR_INVALID_CONFIG;
    if (w<16 || h<16 || !fits_codec(codec_caps(config_profile(config),config>=AVC_ENCODE_CONFIG),w,h) || (w|h)&1 || count<0 || count>VDEC_MAX_SURFACES)
        return VA_STATUS_ERROR_INVALID_PARAMETER;
    const char *socket=getenv("DD_VENC_SOCKET");
    if (!socket || !*socket) return VA_STATUS_ERROR_OPERATION_FAILED;
    unsigned i=0;
    while (find_context(drv,i)) i++;
    if (i==MAX_CONTEXTS) return VA_STATUS_ERROR_MAX_NUM_EXCEEDED;
    for (int j=0;j<count;j++) {
        if (ids[j]>=MAX_SURFACES || !drv->surfaces[ids[j]].state || drv->surfaces[ids[j]].owner)
            return VA_STATUS_ERROR_INVALID_SURFACE;
    }
    unsigned char *packet=config>=AVC_ENCODE_CONFIG ? NULL : malloc(PACKET_CAPACITY);
    if (!packet && config<AVC_ENCODE_CONFIG) return VA_STATUS_ERROR_ALLOCATION_FAILED;
    VAProfile profile=config_profile(config);
    unsigned format=config==AV1_AUTO_CONFIG ? 0 : config_rt_format(config);
    if (config==AV1_AUTO_CONFIG && count) format=drv->surfaces[ids[0]].format;
    // AV1 Profile 0 carries either depth. With no render targets supplied,
    // applications may configure the profile before parsing the sequence header.
    if (profile==VAProfileAV1Profile0 && !count) format=0;
    unsigned bytes=sample_bytes(format);
    unsigned codec=profile==VAProfileAV1Profile0 ? (bytes==2 ? VDEC_AV1_MAIN10 : VDEC_AV1_MAIN8) :
        profile==VAProfileH264High10 ? VDEC_H264_HIGH10 :
        profile==VAProfileVVCMain10 ? VDEC_VVC_MAIN10 : profile==VAProfileHEVCMain10 ? VDEC_HEVC_MAIN10 :
                   profile==VAProfileHEVCMain ? VENC_HEVC :
        profile==VAProfileVP9Profile0 ? VDEC_VP9_PROFILE0 :
        profile==VAProfileVP9Profile2 ? VDEC_VP9_PROFILE2 : VENC_H264;
    asl_decoder *decoder=NULL;
    struct encoder *enc=NULL;
    if (config>=AVC_ENCODE_CONFIG) {
        enc=calloc(1,sizeof(*enc));
        if (!enc) { free(packet); return VA_STATUS_ERROR_ALLOCATION_FAILED; }
        enc->socket=-1;
        enc->cfg=(struct venc_config){.type=VENC_CONFIG_VA,.codec=profile==VAProfileH264High ? VENC_H264 : VENC_HEVC,.profile=profile==VAProfileH264High ? 4 : (int)bytes,
            .fps_num=1,.fps_den=30,.inputs=0,.outputs=1,.output_size=PACKET_CAPACITY};
    } else if (format) {
        decoder=asl_decoder_open(socket,w,h,(w*bytes+63)&~63u,(h+15)&~15u,PACKET_CAPACITY,codec);
        if (!decoder) { free(packet); return VA_STATUS_ERROR_OPERATION_FAILED; }
    }
    drv->contexts[i]=(struct context){.encoder=enc,.decoder=decoder,.width=w,.height=h,.target=VA_INVALID_ID,
        .profile=profile,.format=format,.unit={.data=packet,.capacity=PACKET_CAPACITY}};
    *id=i;
    return VA_STATUS_SUCCESS;
}
static int receive_frame(struct driver *drv, struct context *c);

static VAStatus drain_context(struct driver *drv, struct context *c, int explicit_eof) {
    unsigned pending = 0;
    for (unsigned i = 0; i < VDEC_MAX_SURFACES; ++i) {
        if (c->surfaces[i] && drv->surfaces[c->surfaces[i] - 1].state == SURFACE_PENDING)
            ++pending;
    }
    if (!pending && (!explicit_eof || !c->sequence)) return VA_STATUS_SUCCESS;

    // The deadline bounds completion after an explicit drain or teardown.
    // A surface wait alone never queues EOS.
    struct timespec start, now;
    clock_gettime(CLOCK_MONOTONIC, &start);
    int eos_queued = 0;
    do {
        if (!eos_queued) {
            int status = asl_decoder_drain(c->decoder);
            if (status < 0) return VA_STATUS_ERROR_DECODING_ERROR;
            eos_queued = status == 0;
        }
        if (!pending && eos_queued) return VA_STATUS_SUCCESS;
        int status = receive_frame(drv, c);
        if (status < 0) return VA_STATUS_ERROR_DECODING_ERROR;
        if (!status) --pending;
        clock_gettime(CLOCK_MONOTONIC, &now);
    } while ((pending || !eos_queued) &&
             (now.tv_sec - start.tv_sec) * INT64_C(1000000000) +
                 now.tv_nsec - start.tv_nsec < INT64_C(500000000));
    return (pending || !eos_queued) ? VA_STATUS_ERROR_TIMEDOUT : VA_STATUS_SUCCESS;
}

static void discard_pending_surfaces(struct driver *drv, struct context *c) {
    for (unsigned i = 0; i < VDEC_MAX_SURFACES; ++i) {
        if (!c->surfaces[i]) continue;
        struct surface *surface = &drv->surfaces[c->surfaces[i] - 1];
        if (surface->state == SURFACE_PENDING) surface->state = SURFACE_FAILED;
    }
}

// Optional ASL VA driver interface, resolved through vaGetLibFunc.
int vaASLAv1ObuV1(void) { return 1; }

VAStatus vaASLDrainDecodeV1(VADisplay display, VAContextID id) {
    if (!display) return VA_STATUS_ERROR_INVALID_DISPLAY;
    VADriverContextP ctx = ((VADisplayContextP)display)->pDriverContext;
    LOCK_DRIVER();
    struct driver *drv = ctx->pDriverData;
    struct context *c = find_context(drv, id);
    if (!c) return VA_STATUS_ERROR_INVALID_CONTEXT;
    if (c->encoder) return VA_STATUS_ERROR_INVALID_CONTEXT;
    if (c->drain_requested) return c->drain_status;
    if (c->target != VA_INVALID_ID) return VA_STATUS_ERROR_OPERATION_FAILED;
    c->drain_requested = 1;
    c->drain_status = drain_context(drv, c, 1);
    if (c->drain_status) {
        // Failed surfaces are no longer collected by the receiver. Release
        // their outstanding write fences before dropping the pending state.
        (void)asl_decoder_flush(c->decoder);
        discard_pending_surfaces(drv, c);
    }
    return c->drain_status;
}

VAStatus vaASLResetDecodeV1(VADisplay display, VAContextID id) {
    if (!display) return VA_STATUS_ERROR_INVALID_DISPLAY;
    VADriverContextP ctx = ((VADisplayContextP)display)->pDriverContext;
    LOCK_DRIVER();
    struct driver *drv = ctx->pDriverData;
    struct context *c = find_context(drv, id);
    if (!c) return VA_STATUS_ERROR_INVALID_CONTEXT;
    // A renderer may still hold surfaces submitted before the explicit seek.
    if (c->encoder) return VA_STATUS_ERROR_INVALID_CONTEXT;
    if (!c->drain_requested) (void)drain_context(drv, c, 0);
    if (c->decoder && asl_decoder_flush(c->decoder)) return VA_STATUS_ERROR_DECODING_ERROR;
    discard_pending_surfaces(drv, c);
    c->target = VA_INVALID_ID;
    c->have_picture = 0;
    c->slice_count = 0;
    c->drain_requested = 0;
    asl_h264_reset(&c->unit);
    return VA_STATUS_SUCCESS;
}

static void encoder_close(struct encoder *e) {
    if (e->socket>=0) close(e->socket);
    if (e->output) munmap(e->output,e->cfg.output_size*(e->piped?VENC_PIPE_DEPTH:1));
    free(e);
}

static VAStatus destroy_context(VADriverContextP ctx, VAContextID id) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    struct context *c=find_context(drv,id);
    if (!c) return VA_STATUS_ERROR_INVALID_CONTEXT;
    if (c->vvc_owner) {
        void (*bind)(void *, void (*)(void *, unsigned, int), void *, unsigned) =
            dlsym(RTLD_DEFAULT, "asl_vvc_register");
        if (bind) bind(c->vvc_owner, NULL, NULL, 0);
    }
    if (c->encoder) {
        finish_jobs(drv,c->encoder,VA_INVALID_ID,VA_INVALID_ID,UINT64_MAX);
        encoder_close(c->encoder);
    }
    else if (!c->drain_requested) (void)drain_context(drv, c, 0);
    for (unsigned i=0;i<VDEC_MAX_SURFACES;i++) {
        if (!c->surfaces[i]) continue;
        struct surface *s=&drv->surfaces[c->surfaces[i]-1];
        trace_surface(drv,"detach-context",c->surfaces[i]-1);
        // Completed frames can still be exported after their context is destroyed.
        // The surface owns its DMA-BUF FD until reuse or surface destruction.
        s->capture_bound=false;
        s->owner=0;
        if (s->state == SURFACE_PENDING) s->state = SURFACE_FAILED;
    }
    for (unsigned i=0;i<MAX_BUFFERS;i++) if (drv->buffers[i].data && drv->buffers[i].owner==id) {
        free(drv->buffers[i].data);
        drv->buffers[i].data=NULL;
    }
    if (c->spare.size) close(c->spare.fd);
    asl_decoder_close(c->decoder);
    free(c->unit.data);
    free(c->slices);
    if (drv->trace_raw)
        fprintf(stderr,"ASL RAW slice allocations=%u reused=%u\n",c->slice_allocations,c->slice_reuses);
    free(c->spare_slice);
    memset(c,0,sizeof(*c));
    return VA_STATUS_SUCCESS;
}
static VAStatus create_buffer(VADriverContextP ctx, VAContextID id, VABufferType type, unsigned size,
                              unsigned count, void *data, VABufferID *out) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    struct context *c=find_context(drv,id);
    if (!c) return VA_STATUS_ERROR_INVALID_CONTEXT;
    // Clients size coded buffers from uncompressed dimensions, even for CBR.
    unsigned limit=c->encoder && type==VAEncCodedBufferType ? 128u*1024*1024 : PACKET_CAPACITY;
    if (!size || !count || count>limit/size) return VA_STATUS_ERROR_INVALID_PARAMETER;
    for (unsigned i=0;i<MAX_BUFFERS;i++) if (!drv->buffers[i].data) {
        size_t bytes=(size_t)size*count, storage=bytes;
        void *copy;
        if (type==VASliceDataBufferType && c->spare_bytes>=bytes) {
            copy=c->spare_slice;
            storage=c->spare_bytes;
            c->spare_slice=NULL;
            c->spare_bytes=0;
            ++c->slice_reuses;
        } else {
            // Coded capacity can be tens of MiB. Zero unused pages lazily.
            copy=!data && type==VAEncCodedBufferType ? calloc(1,bytes) : malloc(bytes);
            if (!copy) return VA_STATUS_ERROR_ALLOCATION_FAILED;
            if (type==VASliceDataBufferType) ++c->slice_allocations;
        }
        if (data) memcpy(copy,data,bytes);
        else if (type!=VAEncCodedBufferType) memset(copy,0,bytes);
        drv->buffers[i]=(struct buffer){id,size,count,count,type,copy,.storage_bytes=storage};
        *out=i;
        return VA_STATUS_SUCCESS;
    }
    return VA_STATUS_ERROR_MAX_NUM_EXCEEDED;
}
static struct buffer *find_buffer(VADriverContextP ctx, VABufferID id) {
    struct driver *drv=ctx->pDriverData;
    return id<MAX_BUFFERS && drv->buffers[id].data ? &drv->buffers[id] : NULL;
}
static VAStatus buffer_info(VADriverContextP ctx, VABufferID id, VABufferType *type,
                            unsigned *size, unsigned *count) {
    struct buffer *b=find_buffer(ctx,id);
    if (!b) return VA_STATUS_ERROR_INVALID_BUFFER;
    *type=b->type;
    *size=b->size;
    *count=b->count;
    return VA_STATUS_SUCCESS;
}
static VAStatus sync_buffer(VADriverContextP ctx,VABufferID id,uint64_t timeout) {
    LOCK_DRIVER();
    struct buffer *b=find_buffer(ctx,id);
    if (b && b->type==VAEncCodedBufferType) {
        struct driver *drv=ctx->pDriverData;
        struct encoder *e=drv->contexts[b->owner].encoder;
        if (!e || e->broken) return VA_STATUS_ERROR_ENCODING_ERROR;
        return finish_jobs(drv,e,id,VA_INVALID_ID,timeout);
    }
    if (!b) return VA_STATUS_ERROR_INVALID_BUFFER;
    return VA_STATUS_SUCCESS;
}
static VAStatus map_buffer(VADriverContextP ctx,VABufferID id,void **data) {
    LOCK_DRIVER();
    struct buffer *b=find_buffer(ctx,id);
    if (!b) return VA_STATUS_ERROR_INVALID_BUFFER;
    if (b->type==VAEncCodedBufferType) {
        VAStatus status=sync_buffer(ctx,id,UINT64_MAX);
        if (status) return status;
        if (!b->segment.size) return VA_STATUS_ERROR_INVALID_BUFFER;
    }
    if (b->derived && !b->maps) {
        struct dma_buf_sync sync = {.flags=DMA_BUF_SYNC_START | DMA_BUF_SYNC_RW};
        if (ioctl(b->fd, DMA_BUF_IOCTL_SYNC, &sync)) return VA_STATUS_ERROR_OPERATION_FAILED;
    }
    if (b->derived) ++b->maps;
    *data=b->type==VAEncCodedBufferType ? (void *)&b->segment : b->data;
    return VA_STATUS_SUCCESS;
}
static VAStatus unmap_buffer(VADriverContextP ctx,VABufferID id) {
    LOCK_DRIVER();
    struct buffer *b = find_buffer(ctx,id);
    if (!b) return VA_STATUS_ERROR_INVALID_BUFFER;
    if (b->derived) {
        if (!b->maps) return VA_STATUS_ERROR_INVALID_PARAMETER;
        if (b->maps == 1) {
            struct dma_buf_sync sync = {.flags=DMA_BUF_SYNC_END | DMA_BUF_SYNC_RW};
            if (ioctl(b->fd, DMA_BUF_IOCTL_SYNC, &sync)) return VA_STATUS_ERROR_OPERATION_FAILED;
        }
        --b->maps;
    }
    return VA_STATUS_SUCCESS;
}
static VAStatus destroy_buffer(VADriverContextP ctx,VABufferID id) {
    LOCK_DRIVER();
    struct buffer *b=find_buffer(ctx,id);
    if (!b) return VA_STATUS_ERROR_INVALID_BUFFER;
    if (b->type==VAEncCodedBufferType) {
        VAStatus status=sync_buffer(ctx,id,UINT64_MAX);
        if (status && status!=VA_STATUS_ERROR_ENCODING_ERROR) return status;
    }
    if (b->derived) {
        if (b->exports || b->maps) return VA_STATUS_ERROR_SURFACE_BUSY;
        munmap(b->data,b->size);
        close(b->fd);
    } else {
        // Keep one bounded scratch allocation per decoder, never a mapped image or a surface FD.
        struct context *c=find_context(ctx->pDriverData,b->owner);
        if (c && b->type==VASliceDataBufferType && b->storage_bytes<=256*1024 &&
            b->storage_bytes>c->spare_bytes) {
            free(c->spare_slice);
            c->spare_slice=b->data;
            c->spare_bytes=b->storage_bytes;
        } else free(b->data);
    }
    b->data=NULL;
    return VA_STATUS_SUCCESS;
}
static VAStatus buffer_elements(VADriverContextP ctx,VABufferID id,unsigned n) {
    LOCK_DRIVER();
    struct buffer *b=find_buffer(ctx,id);
    if (!b) return VA_STATUS_ERROR_INVALID_BUFFER;
    if (n>b->capacity) return VA_STATUS_ERROR_INVALID_PARAMETER;
    b->count=n;
    return VA_STATUS_SUCCESS;
}
static VAStatus sync2(VADriverContextP ctx,VASurfaceID id,uint64_t timeout);

static VAStatus begin_error(VAContextID context,VASurfaceID surface,const char *stage,VAStatus status) {
    struct timespec now;
    clock_gettime(CLOCK_MONOTONIC,&now);
    fprintf(stderr,"ASL VA ns=%lld event=begin-failed pid=%ld context=%u surface=%u stage=%s status=0x%x\n",
            (long long)now.tv_sec*1000000000LL+now.tv_nsec,(long)getpid(),context,surface,stage,(unsigned)status);
    return status;
}

static VAStatus begin(VADriverContextP ctx,VAContextID id,VASurfaceID target) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    struct context *c=find_context(drv,id);
    if (!c) return begin_error(id,target,"context",VA_STATUS_ERROR_INVALID_CONTEXT);
    if (c->drain_requested) return begin_error(id,target,"drained",VA_STATUS_ERROR_OPERATION_FAILED);
    if (target>=MAX_SURFACES || !drv->surfaces[target].state) return begin_error(id,target,"surface",VA_STATUS_ERROR_INVALID_SURFACE);
    struct surface *s=&drv->surfaces[target];
    if (c->encoder) {
        if (s->width>c->width || s->height>c->height || s->format!=c->format || c->target!=VA_INVALID_ID)
            return VA_STATUS_ERROR_INVALID_PARAMETER;
        if (s->owner && drv->contexts[s->owner-1].target==target)
            return VA_STATUS_ERROR_SURFACE_BUSY;
        c->target=target;
        trace_surface(drv,"encode-sync",target);
        VAStatus status=sync2(ctx,target,UINT64_C(2000000000));
        if (status) {
            c->target=VA_INVALID_ID;
            return status;
        }
        trace_surface(drv,"encode-begin",target);
        c->encoder->coded=VA_INVALID_ID;
        return VA_STATUS_SUCCESS;
    }
    VAStatus waited=finish_readers(drv,target,UINT64_MAX);
    if (waited) return waited;
    if (encoding_surface(drv,target)) return VA_STATUS_ERROR_SURFACE_BUSY;
    if (s->owner && s->owner!=id+1) return begin_error(id,target,"owner",VA_STATUS_ERROR_SURFACE_BUSY);
    if (s->owner) trace_surface(drv,"reuse-request",target);
    if (s->state==SURFACE_PENDING) {
        if (s->av1_undisplayed) {
            // The caller has recycled this surface without requesting its pixels.
            // MediaCodec keeps the decode reference in its own slots.
            s->state=SURFACE_IDLE;
        } else {
            trace_surface(drv,"encode-sync",target);
        VAStatus status=sync2(ctx,target,UINT64_C(2000000000));
            if (status) {
                trace_surface(drv,"reuse-wait-failed",target);
                return begin_error(id,target,"wait-for-reuse",status);
            }
        }
    }
    if (!c->decoder) {
        unsigned bytes=sample_bytes(s->format);
        unsigned codec=bytes==2 ? VDEC_AV1_MAIN10 : VDEC_AV1_MAIN8;
        c->decoder=asl_decoder_open(getenv("DD_VENC_SOCKET"),c->width,c->height,
            (c->width*bytes+63)&~63u,(c->height+15)&~15u,PACKET_CAPACITY,codec);
        if (!c->decoder) return begin_error(id,target,"decoder-open",VA_STATUS_ERROR_OPERATION_FAILED);
        c->format=s->format;
    }
    if (s->format != c->format) return begin_error(id,target,"format",VA_STATUS_ERROR_UNSUPPORTED_RT_FORMAT);
    unsigned bytes_per_sample=sample_bytes(s->format);
    if (((s->width*bytes_per_sample+63)&~63u)!=((c->width*bytes_per_sample+63)&~63u) ||
        ((s->height+15)&~15u)!=((c->height+15)&~15u))
        return begin_error(id,target,"layout",VA_STATUS_ERROR_INVALID_SURFACE);
    const int previously_bound = s->owner != 0;
    if (!s->owner) {
        unsigned slot=0;
        while (slot<VDEC_MAX_SURFACES && c->surfaces[slot]) slot++;
        if (slot==VDEC_MAX_SURFACES) return begin_error(id,target,"slot",VA_STATUS_ERROR_MAX_NUM_EXCEEDED);
        s->slot=slot;
        s->owner=id+1;
        c->surfaces[slot]=target+1;
    }
    if (s->raw_fd>=0) {
        if (previously_bound && asl_decoder_release_raw(c->decoder,s->slot)<0)
            return begin_error(id,target,"release-raw",VA_STATUS_ERROR_OPERATION_FAILED);
        trace_surface(drv,"release",target);
        if (drv->trace_raw) fprintf(stderr,"ASL RAW release slot=%u token=%lld\n",s->slot,(long long)s->token);
        close(s->raw_fd);
        s->raw_fd=-1;
    }
    c->target=target; c->have_picture=0; c->av1_original_obus=false; c->av1_data_before_slices=0; c->hevc_parameters=0; c->slice_count=0;
    asl_h264_reset(&c->unit);
    return VA_STATUS_SUCCESS;
}
/* A full-OBU VA client can provide sequence and frame headers alongside its tile
 * group. Tile payload alone omits control bits that MediaCodec needs. */
struct av1_tile_range { size_t first, end; };
struct av1_headers {
    const uint8_t *sequence, *frame;
    size_t sequence_size, frame_size;
    bool frame_extended;
};

struct av1_bits {
    const uint8_t *data;
    size_t bit, limit;
    bool failed;
};

static unsigned av1_read(struct av1_bits *bits,unsigned count) {
    if (count>bits->limit-bits->bit) {
        bits->failed=true;
        return 0;
    }
    unsigned value=0;
    for (unsigned i=0;i<count;i++,bits->bit++)
        value=(value<<1)|((bits->data[bits->bit/8]>>(7-bits->bit%8))&1);
    return value;
}

/* AV1 sections 5.5.1 and 5.9.2. The generated display OBU is only
 * defined here for an untimed base layer with no display frame IDs. */
static struct av1_reference_syntax av1_reference_syntax(const uint8_t *data,size_t size) {
    struct av1_bits bits={.data=data,.limit=size*8};
    av1_read(&bits,3);
    av1_read(&bits,1);
    if (av1_read(&bits,1) || av1_read(&bits,1)) return (struct av1_reference_syntax){0};
    const bool initial_delay=av1_read(&bits,1);
    if (av1_read(&bits,5) || av1_read(&bits,12)) return (struct av1_reference_syntax){0};
    if (av1_read(&bits,5)>7) av1_read(&bits,1);
    if (initial_delay && av1_read(&bits,1)) av1_read(&bits,4);
    const unsigned width_bits=av1_read(&bits,4)+1;
    const unsigned height_bits=av1_read(&bits,4)+1;
    av1_read(&bits,width_bits+height_bits);
    if (av1_read(&bits,1)) return (struct av1_reference_syntax){0};
    av1_read(&bits,7);
    const bool order_hint=av1_read(&bits,1);
    if (order_hint) av1_read(&bits,2);
    const unsigned screen_tools=av1_read(&bits,1) ? 2 : av1_read(&bits,1);
    const unsigned integer_mv=screen_tools ? (av1_read(&bits,1) ? 2 : av1_read(&bits,1)) : 0;
    const unsigned order_hint_bits=order_hint ? av1_read(&bits,3)+1 : 0;
    return (struct av1_reference_syntax){order_hint_bits,screen_tools,integer_mv,!bits.failed};
}

static int av1_show_reference_slot(const struct av1_headers *headers,
                                   struct av1_reference_syntax syntax) {
    if (!syntax.supported || headers->frame_extended) return -1;
    struct av1_bits bits={.data=headers->frame,.limit=headers->frame_size*8};
    if (av1_read(&bits,1) || av1_read(&bits,2)!=1 ||
        av1_read(&bits,1) || !av1_read(&bits,1)) return -1;
    const bool resilient=av1_read(&bits,1);
    av1_read(&bits,1);
    const bool screen_tools=syntax.screen_tools==2 ? av1_read(&bits,1) : syntax.screen_tools;
    if (screen_tools && syntax.integer_mv==2) av1_read(&bits,1);
    av1_read(&bits,1+syntax.order_hint_bits);
    if (!resilient) av1_read(&bits,3);
    const unsigned refresh=av1_read(&bits,8);
    if (bits.failed || !refresh) return -1;
    for (int slot=0;slot<8;slot++)
        if (refresh&(1u<<slot)) return slot;
    return -1;
}

static size_t av1_complete_frame(const uint8_t *data,size_t size,
                                 struct av1_tile_range tiles,size_t *skip,struct av1_headers *parsed) {
    const uint8_t *start=data;
    unsigned headers=0, groups=0, sequences=0;
    size_t frame_start=0;
    bool combined=false;
    while (size) {
        const size_t obu_start=data-start;
        const uint8_t header=*data++;
        --size;
        if ((header&0x81) || !(header&2)) return false;
        const unsigned type=(header>>3)&15;
        if (header&4) {
            if (!size || (*data&7)) return false;
            ++data;
            --size;
        }
        uint64_t payload=0;
        unsigned shift=0;
        for (;;) {
            if (!size || shift==56) return false;
            uint8_t byte=*data++;
            --size;
            payload|=(uint64_t)(byte&127)<<shift;
            if (!(byte&128)) break;
            shift+=7;
        }
        if (payload>size) return false;
        switch (type) {
        case 1: /* sequence header */
            if (headers || !payload || ++sequences>1) return false;
            if (parsed) {
                parsed->sequence=data;
                parsed->sequence_size=payload;
            }
            break;
        case 2: /* temporal delimiter */
            if (payload || headers) return false;
            break;
        case 3: /* frame header */
        case 6: /* frame including its tile group */
            if (!payload) return 0;
            if (headers) {
                if (!tiles.end || tiles.first<obu_start) return 0;
                frame_start=obu_start;
                groups=0;
            }
            headers=1;
            combined=type==6;
            if (parsed) {
                parsed->frame=data;
                parsed->frame_size=payload;
                parsed->frame_extended=header&4;
            }
            break;
        case 4: /* tile group */
            if (headers!=1 || combined || !payload) return false;
            ++groups;
            break;
        case 5: /* metadata */
        case 15: /* padding */
            break;
        default:
            return false;
        }
        data+=(size_t)payload;
        size-=(size_t)payload;
        if (tiles.end && (type==4 || type==6) && (size_t)(data-start)>=tiles.end) {
            if (tiles.first<frame_start || (size_t)(data-start)-payload>=tiles.end) return 0;
            *skip=frame_start;
            return (size_t)(data-start)-frame_start;
        }
    }
    return !tiles.end && headers==1 && (combined || groups) ? data-start : 0;
}

static struct av1_tile_range av1_slice_range(const struct context *c,size_t bytes) {
    struct av1_tile_range tiles={.first=bytes};
    const VASliceParameterBufferAV1 *slices=c->slices;
    for (size_t j=0;j<c->slice_count;j++) {
        size_t offset=slices[j].slice_data_offset, length=slices[j].slice_data_size;
        if (slices[j].slice_data_flag!=VA_SLICE_DATA_FLAG_ALL ||
            offset>bytes || !length || length>bytes-offset)
            return (struct av1_tile_range){0};
        if (offset<tiles.first) tiles.first=offset;
        if (offset+length>tiles.end) tiles.end=offset+length;
    }
    return tiles;
}

#include "va_encode.h"

static VAStatus render(VADriverContextP ctx,VAContextID id,VABufferID *ids,int count) {
    LOCK_DRIVER();
    struct context *c=find_context(ctx->pDriverData,id);
    if (!c || c->target==VA_INVALID_ID) return VA_STATUS_ERROR_INVALID_CONTEXT;
    if (c->encoder) return encode_params(ctx,id,c->encoder,ids,count);
    const int hevc=c->profile==VAProfileHEVCMain || c->profile==VAProfileHEVCMain10;
    const bool vp9=c->profile==VAProfileVP9Profile0 || c->profile==VAProfileVP9Profile2;
    const bool av1=c->profile==VAProfileAV1Profile0;
    const size_t slice_size=av1 ? sizeof(VASliceParameterBufferAV1) :
        vp9 ? sizeof(VASliceParameterBufferVP9) :
        hevc ? sizeof(VASliceParameterBufferHEVC) : sizeof(VASliceParameterBufferH264);
    for (int i=0;i<count;i++) {
        struct buffer *b=find_buffer(ctx,ids[i]);
        if (!b || b->owner!=id) return VA_STATUS_ERROR_INVALID_BUFFER;
        if (c->profile == VAProfileVVCMain10) {
            if (b->type == VASliceDataBufferType) {
                uint32_t length = b->size * b->count;
                if (sizeof(length) + length > c->unit.capacity - c->unit.size)
                    return VA_STATUS_ERROR_INVALID_PARAMETER;
                memcpy(c->unit.data + c->unit.size, &length, sizeof(length));
                c->unit.size += sizeof(length);
                memcpy(c->unit.data + c->unit.size, b->data, length);
                c->unit.size += length;
            }
            continue;
        }
        switch((unsigned)b->type) {
        case ASL_AV1_OBU_BUFFER: {
            const size_t bytes=(size_t)b->size*b->count;
            if (!av1 || !c->have_picture || c->av1_data_before_slices || !bytes || bytes>c->unit.capacity-c->unit.size)
                return VA_STATUS_ERROR_INVALID_PARAMETER;
            memcpy(c->unit.data+c->unit.size,b->data,bytes);
            c->unit.size+=bytes;
            c->av1_original_obus=true;
            break;
        }
        case ASL_HEVC_PARAMETER_BUFFER: {
            const uint8_t *nal=b->data;
            const size_t size=(size_t)b->size*b->count;
            const unsigned index=c->hevc_parameters;
            if (!hevc || index>=3 || size<3 || c->unit.capacity-c->unit.size<7 ||
                nal[0]!=(32+index)*2 || nal[1]!=1)
                return VA_STATUS_ERROR_INVALID_PARAMETER;
            uint8_t *dest=c->unit.data+c->unit.size;
            const size_t escaped=dmd_rbsp_escape(nal+2,size-2,dest+6,c->unit.capacity-c->unit.size-6);
            if (!escaped) return VA_STATUS_ERROR_ALLOCATION_FAILED;
            memcpy(dest, (uint8_t[]){0,0,0,1,nal[0],nal[1]}, 6);
            c->unit.size+=6+escaped;
            ++c->hevc_parameters;
            break;
        }
        case VAPictureParameterBufferType:
            if (av1) {
                if (b->size!=sizeof(VADecPictureParameterBufferAV1) || b->count!=1)
                    return VA_STATUS_ERROR_INVALID_PARAMETER;
                const VADecPictureParameterBufferAV1 *picture=b->data;
                c->av1_show_frame=picture->pic_info_fields.bits.show_frame;
                if (picture->bit_depth_idx!=(c->format==VA_RT_FORMAT_YUV420_10 ? 1 : 0))
                    return VA_STATUS_ERROR_DECODING_ERROR;
                c->have_picture=1;
                break;
            }
            if (vp9) {
                if (b->size!=sizeof(VADecPictureParameterBufferVP9) || b->count!=1)
                    return VA_STATUS_ERROR_INVALID_PARAMETER;
                const VADecPictureParameterBufferVP9 *picture=b->data;
                if (picture->bit_depth!=(c->profile==VAProfileVP9Profile2 ? 10 : 8))
                    return VA_STATUS_ERROR_DECODING_ERROR;
                c->have_picture=1;
                break;
            }
            if (hevc) {
                if (b->size!=sizeof(c->hevc_picture) || b->count!=1) return VA_STATUS_ERROR_INVALID_PARAMETER;
                memcpy(&c->hevc_picture,b->data,sizeof(c->hevc_picture));
                if (c->hevc_parameters!=3 && (!dmd_hevc_can_build(&c->hevc_picture) ||
                    c->hevc_picture.num_long_term_ref_pic_sps ||
                    c->hevc_picture.pic_fields.bits.scaling_list_enabled_flag))
                    return VA_STATUS_ERROR_DECODING_ERROR;
                c->have_picture=1;
                break;
            }
            if (b->size!=sizeof(c->picture) || b->count!=1) return VA_STATUS_ERROR_INVALID_PARAMETER;
            memcpy(&c->picture,b->data,sizeof(c->picture));
            if (c->profile==VAProfileH264High10 &&
                (c->picture.bit_depth_luma_minus8!=2 ||
                 c->picture.bit_depth_chroma_minus8!=2 ||
                 c->picture.seq_fields.bits.chroma_format_idc!=1))
                return VA_STATUS_ERROR_DECODING_ERROR;
            c->have_picture=1;
            break;
        case VAIQMatrixBufferType:
            break;
        case VASliceParameterBufferType: {
            if (b->size!=slice_size || !b->count ||
                c->slice_count+b->count>PACKET_CAPACITY/slice_size)
                return VA_STATUS_ERROR_INVALID_PARAMETER;
            size_t total=c->slice_count+b->count;
            size_t bytes=total*slice_size;
            if (bytes>c->slice_capacity) {
                void *p=realloc(c->slices,bytes);
                if (!p) return VA_STATUS_ERROR_ALLOCATION_FAILED;
                c->slices=p;
                c->slice_capacity=bytes;
            }
            memcpy((uint8_t *)c->slices+c->slice_count*slice_size,b->data,b->count*slice_size);
            c->slice_count=total;
            break;
        }
        case VASliceDataBufferType: {
            if (!c->have_picture) return VA_STATUS_ERROR_INVALID_PARAMETER;
            if (av1) {
                const size_t bytes=(size_t)b->size*b->count;
                if (!bytes || bytes>c->unit.capacity-c->unit.size || c->av1_data_before_slices)
                    return VA_STATUS_ERROR_INVALID_PARAMETER;
                if (c->slice_count) {
                    const struct av1_tile_range tiles=av1_slice_range(c,bytes);
                    if (!tiles.end) return VA_STATUS_ERROR_INVALID_PARAMETER;
                    if (!c->av1_original_obus) {
                        size_t skip=0;
                        const size_t frame=av1_complete_frame(b->data,bytes,tiles,&skip,NULL);
                        if (!frame) return VA_STATUS_ERROR_DECODING_ERROR;
                        memcpy(c->unit.data+c->unit.size,(const uint8_t *)b->data+skip,frame);
                        c->unit.size+=frame;
                    }
                    c->slice_count=0;
                    break;
                } else {
                    // The slice-data buffer can precede its tile parameters.
                    c->av1_data_before_slices=bytes;
                }
                if (!c->av1_original_obus) {
                    memcpy(c->unit.data+c->unit.size,b->data,bytes);
                    c->unit.size+=bytes;
                }
                break;
            }
            if (!c->slice_count) return VA_STATUS_ERROR_INVALID_PARAMETER;
            if (vp9) {
                const VASliceParameterBufferVP9 *slice=c->slices;
                const size_t bytes=(size_t)b->size*b->count;
                const size_t offset=slice->slice_data_offset, length=slice->slice_data_size;
                if (c->unit.size || c->slice_count!=1 || slice->slice_data_flag!=VA_SLICE_DATA_FLAG_ALL ||
                    offset>bytes || !length || length>bytes-offset || length>c->unit.capacity)
                    return VA_STATUS_ERROR_INVALID_PARAMETER;
                if (((struct driver *)ctx->pDriverData)->trace_surface && c->sequence < 4) {
                    const uint8_t *packet=(const uint8_t *)b->data+offset;
                    fprintf(stderr, "ASL VA event=vp9-header pid=%ld context=%u surface=%u token=%lld bytes=%zu header=0x%02x\n",
                            (long)getpid(), id, c->target, (long long)c->sequence+1, length, packet[0]);
                }
                memcpy(c->unit.data,(const uint8_t *)b->data+offset,length);
                c->unit.size=length;
                c->slice_count=0;
                break;
            }
            if (hevc) {
                const VASliceParameterBufferHEVC *slices=c->slices;
                const size_t bytes=(size_t)b->size*b->count;
                for (size_t j=0;j<c->slice_count;j++) {
                    size_t offset=slices[j].slice_data_offset, length=slices[j].slice_data_size;
                    if (slices[j].slice_data_flag!=VA_SLICE_DATA_FLAG_ALL ||
                        offset>bytes || length>bytes-offset || length<2)
                        return VA_STATUS_ERROR_INVALID_PARAMETER;
                    VAStatus st=asl_h264_append_nal(&c->unit,(const uint8_t *)b->data+offset,length);
                    if (st) return st;
                }
                c->slice_count=0;
                break;
            }
            const VASliceParameterBufferH264 *s=c->slices;
            VAStatus status=asl_h264_note_slices(&c->unit,&c->picture,s,c->slice_count,
                                                 b->data,(size_t)b->size*b->count);
            if (status) return status;
            VAStatus st=asl_h264_append_slices(&c->unit,s,c->slice_count,b->data,(size_t)b->size*b->count);
            if (st) return st;
            c->slice_count=0;
            break;
        }
        default: return VA_STATUS_ERROR_UNSUPPORTED_BUFFERTYPE;
        }
    }
    return VA_STATUS_SUCCESS;
}
static int receive_frame_mode(struct driver *drv,struct context *c,bool nonblocking) {
    int64_t tokens[VDEC_MAX_SURFACES] = {0};
    uint8_t keep_backing[VDEC_MAX_SURFACES] = {0};
    for (unsigned i=0;i<VDEC_MAX_SURFACES;i++) {
        if (!c->surfaces[i]) continue;
        struct surface *s=&drv->surfaces[c->surfaces[i]-1];
        if (s->state==SURFACE_PENDING) {
            // One serialized receive can materialize at most one frame. No
            // client may see this spare until a copy transfers ownership.
            if (!s->capture_bound) {
                struct asl_nv12_surface *a=&s->allocation;
                if (a->fd<0) {
                    a=&c->spare;
                    // Let MediaCodec acquire its output pool before reserving a
                    // linear fallback. PEEK retains the same output for receive.
                    // A polling caller must never pay the blocking peek timeout.
                    if (!a->size && !nonblocking) {
                        struct asl_decode_frame ready;
                        int result=asl_decoder_peek(c->decoder,&ready);
                        if (result) return result;
                        if (!(ready.flags&VDEC_EVENT_FRAME))
                            return ready.flags&VDEC_EVENT_EOS ? -1 : 1;
                    }
                    if (!a->size && asl_nv12_allocate(s->width,s->height,
                            (s->width*sample_bytes(s->format)+63)&~63u,(s->height+15)&~15u,a)<0)
                        return -1;
                }
                if (asl_decoder_bind_surface(c->decoder,i,a)<0) return -1;
                s->capture_bound=true;
            }
            tokens[i]=s->token;
            keep_backing[i]=s->keep_backing;
        }
    }
    struct asl_decode_frame frame;
    int result=asl_decoder_receive_pending(c->decoder,tokens,keep_backing,nonblocking,&frame);
    if (result || !(frame.flags&VDEC_EVENT_FRAME))
        return result ? result : ((frame.flags & VDEC_EVENT_EOS) ? -1 : 1);
    for (unsigned i=0;i<VDEC_MAX_SURFACES;i++) {
        if (tokens[i] && tokens[i]==frame.pts_us) {
            struct surface *s=&drv->surfaces[c->surfaces[i]-1];
            if (frame.raw) {
                s->raw_allocation=(struct asl_nv12_surface){.width=s->width,.height=s->height};
                s->raw_fd=asl_decoder_get_raw(c->decoder,i,&s->raw_allocation);
                if (s->raw_fd<0) return -1;
                if (drv->trace_raw) fprintf(stderr,"ASL RAW lease slot=%u token=%lld\n",i,(long long)s->token);
            }
            if (!frame.raw && s->allocation.fd<0) {
                // The copy belongs exclusively to this surface from now on.
                // Rebind pending slots before the next write. Keep live AImage
                // leases attached until their owners release them.
                s->allocation=c->spare;
                s->allocation.width=s->width;
                s->allocation.height=s->height;
                c->spare=(struct asl_nv12_surface){0};
                for (unsigned k=0;k<VDEC_MAX_SURFACES;k++) {
                    if (!c->surfaces[k]) continue;
                    struct surface *other=&drv->surfaces[c->surfaces[k]-1];
                    if (other->allocation.fd<0) other->capture_bound=false;
                }
            }
            s->state=SURFACE_READY;
            trace_surface(drv,"ready",c->surfaces[i]-1);
            return 0;
        }
    }
    return -1;
}
static int receive_frame(struct driver *drv, struct context *c) {
    return receive_frame_mode(drv, c, false);
}

// Try one ready output while the encoder owns the previous frame.
static void prefetch_decode(struct driver *drv,unsigned owner) {
    if (!owner) return;
    struct context *c=&drv->contexts[owner-1];
    if (!c->decoder || c->drain_requested) return;
    for (unsigned i=0;i<VDEC_MAX_SURFACES;i++) {
        if (!c->surfaces[i] || drv->surfaces[c->surfaces[i]-1].state!=SURFACE_PENDING) continue;
        if (receive_frame_mode(drv,c,true)<0) {
            (void)asl_decoder_flush(c->decoder);
            discard_pending_surfaces(drv,c);
        }
        return;
    }
}

static void *receive_fenced_frames(void *argument) {
    struct driver *drv=argument;
    pthread_mutex_lock(&drv->mutex);
    while (!drv->stopping) {
        bool pending=false;
        for (unsigned i=0;i<MAX_CONTEXTS;i++) {
            struct context *c=&drv->contexts[i];
            if (!c->decoder) continue;
            for (unsigned slot=0;slot<VDEC_MAX_SURFACES;slot++) {
                if (!c->surfaces[slot]) continue;
                const struct surface *s=&drv->surfaces[c->surfaces[slot]-1];
                if (s->state!=SURFACE_PENDING || !s->fenced) continue;
                pending=true;
                if (receive_frame_mode(drv,c,true)<0) {
                    // Unblock consumers of canceled work and report failure through VA.
                    (void)asl_decoder_flush(c->decoder);
                    discard_pending_surfaces(drv,c);
                }
                break;
            }
        }
        if (!pending) {
            pthread_cond_wait(&drv->pending,&drv->mutex);
        } else {
            struct timespec deadline;
            clock_gettime(CLOCK_REALTIME,&deadline);
            deadline.tv_nsec+=2000000;
            if (deadline.tv_nsec>=1000000000) {
                deadline.tv_sec++;
                deadline.tv_nsec-=1000000000;
            }
            pthread_cond_timedwait(&drv->pending,&drv->mutex,&deadline);
        }
    }
    pthread_mutex_unlock(&drv->mutex);
    return NULL;
}

/* Isolated experiment: the index is generated from the same test fixture. */
static size_t vvc_start_code(const uint8_t *data, size_t size, size_t from,
                             size_t *header) {
    for (size_t i = from; i + 3 < size; ++i) {
        if (data[i] || data[i+1]) continue;
        if (data[i+2] == 1) { *header = i+3; return i; }
        if (!data[i+2] && data[i+3] == 1) { *header = i+4; return i; }
    }
    *header = size;
    return size;
}

static int vvc_matches(const uint8_t *au, size_t size, const uint8_t *slices,
                       size_t remaining) {
    size_t start;
    vvc_start_code(au, size, 0, &start);
    while (start + 2 <= size) {
        size_t next;
        size_t end = vvc_start_code(au, size, start + 2, &next);
        if ((au[start+1] >> 3) < 12) {
            uint32_t length;
            if (remaining < sizeof(length)) return 0;
            memcpy(&length, slices, sizeof(length));
            slices += sizeof(length);
            remaining -= sizeof(length);
            if (length != end - start || length > remaining ||
                memcmp(au + start, slices, length)) return 0;
            slices += length;
            remaining -= length;
        }
        start = next;
    }
    return remaining == 0;
}


static int vvc_resolve(struct context *c) {
    size_t (*take)(void **, uint8_t *, size_t, size_t,
                   int (*)(const uint8_t *, size_t, const uint8_t *, size_t)) =
        dlsym(RTLD_DEFAULT, "asl_vvc_take");
    if (!take) return 0;
    c->unit.size = take(&c->vvc_owner, c->unit.data, c->unit.capacity,
                        c->unit.size, vvc_matches);
    return c->unit.size != 0;
}

static void vvc_reset(void *opaque, unsigned id, int eof) {
    VADriverContextP ctx = opaque;
    LOCK_DRIVER();
    struct driver *drv = ctx->pDriverData;
    struct context *c = find_context(drv, id);
    if (!c || c->profile != VAProfileVVCMain10) return;
    if (eof && !c->drain_requested && drain_context(drv, c, 1))
        fprintf(stderr, "ASL VVC pre-reset drain failed\n");
    if (asl_decoder_flush(c->decoder))
        fprintf(stderr, "ASL VVC reset failed\n");
    discard_pending_surfaces(drv, c);
    c->drain_requested = 0;
    c->target = VA_INVALID_ID;
    c->have_picture = 0;
    c->slice_count = 0;
    asl_h264_reset(&c->unit);
    fprintf(stderr, "ASL VVC reset eof=%d\n", eof);
}

/* Materialize hidden inter references for clients that reuse the same VA
 * surface when show_existing_frame appears. MediaCodec only returns shown frames. */
static VAStatus vp9_output_reference(struct asl_h264_access_unit *unit, bool *reference_only) {
    const uint8_t header=unit->data[0];
    // Match frame_marker=2, show_existing_frame=0, frame_type=inter, show_frame=0.
    if ((header&0xce)!=0x84) return VA_STATUS_SUCCESS;
    if (unit->size<3) return VA_STATUS_ERROR_INVALID_PARAMETER;
    // A hidden intra-only frame carries additional syntax before the refresh mask.
    if (unit->data[1]&0x80) return VA_STATUS_SUCCESS;
    unsigned refresh=((unsigned)unit->data[1]<<8)|unit->data[2];
    // Intra-only is followed by two context-reset bits unless error-resilient mode is set.
    refresh=(refresh>>(header&1 ? 7 : 5))&0xff;
    if (!refresh) {
        *reference_only=true;
        return VA_STATUS_SUCCESS;
    }
    const unsigned slot=__builtin_ctz(refresh);
    const size_t size=unit->size;
    unsigned bytes=1;
    for (size_t remaining=size>>8;remaining;remaining>>=8) ++bytes;
    if (bytes>4 || unit->capacity-size<3+2*bytes) return VA_STATUS_ERROR_ALLOCATION_FAILED;
    const uint8_t marker=0xc1|((bytes-1)<<3);
    uint8_t *dest=unit->data+size;
    *dest++=(header&0xf0)|8|slot;
    *dest++=marker;
    for (unsigned i=0;i<bytes;i++) *dest++=(uint8_t)(size>>(8*i));
    *dest++=1;
    for (unsigned i=1;i<bytes;i++) *dest++=0;
    *dest++=marker;
    unit->size=dest-unit->data;
    return VA_STATUS_SUCCESS;
}
static VAStatus end(VADriverContextP ctx,VAContextID id) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    struct context *c=find_context(drv,id);
    if (!c || c->target==VA_INVALID_ID) return VA_STATUS_ERROR_INVALID_CONTEXT;
    if (c->encoder) {
        struct surface *source=&drv->surfaces[c->target];
        VAStatus status=encode_frame(ctx,id,c,source);
        if (status || !c->encoder->piped)
            trace_surface(drv,status ? "encode-error" : "encode-done",c->target);
        c->target=VA_INVALID_ID;
        return status;
    }
    if (c->av1_data_before_slices) {
        const size_t bytes=c->av1_data_before_slices;
        const struct av1_tile_range tiles=av1_slice_range(c,bytes);
        if (!tiles.end) return VA_STATUS_ERROR_INVALID_PARAMETER;
        if (!c->av1_original_obus) {
            const size_t prefix=c->unit.size-bytes;
            size_t skip=0;
            const size_t frame=av1_complete_frame(c->unit.data+prefix,bytes,tiles,&skip,NULL);
            if (!frame) return VA_STATUS_ERROR_DECODING_ERROR;
            if (skip) memmove(c->unit.data+prefix,c->unit.data+prefix+skip,frame);
            c->unit.size=prefix+frame;
        }
        c->av1_data_before_slices=0;
        c->slice_count=0;
    }
    if (!c->unit.size || c->slice_count) return VA_STATUS_ERROR_INVALID_PARAMETER;
    bool reference_only=false, av1_requested_reference=false;
    if (c->profile==VAProfileVVCMain10 && !vvc_resolve(c)) {
        fprintf(stderr, "ASL VVC unmatched slices at sequence %lld\n", (long long)c->sequence);
        return VA_STATUS_ERROR_DECODING_ERROR;
    }
    if (c->profile==VAProfileHEVCMain || c->profile==VAProfileHEVCMain10) {
        if (c->hevc_parameters && c->hevc_parameters!=3) return VA_STATUS_ERROR_INVALID_PARAMETER;
        if (!c->hevc_parameters) {
            unsigned char header[2048];
            size_t vps=dmd_hevc_build_vps_nalu(&c->hevc_picture,c->profile,header,sizeof(header));
            size_t sps=dmd_hevc_build_sps_nalu(&c->hevc_picture,c->profile,header+vps,sizeof(header)-vps);
            size_t pps=dmd_hevc_build_pps_nalu(&c->hevc_picture,header+vps+sps,sizeof(header)-vps-sps);
            size_t size=vps+sps+pps;
            if (!vps || !sps || !pps || size>c->unit.capacity-c->unit.size)
                return VA_STATUS_ERROR_DECODING_ERROR;
            memmove(c->unit.data+size,c->unit.data,c->unit.size);
            memcpy(c->unit.data,header,size);
            c->unit.size+=size;
        }
    } else if (c->profile==VAProfileAV1Profile0) {
        struct av1_headers headers={0};
        if (!av1_complete_frame(c->unit.data,c->unit.size,(struct av1_tile_range){0},NULL,&headers))
            return VA_STATUS_ERROR_DECODING_ERROR;
        if (drv->trace_surface && c->sequence < 4)
            fprintf(stderr, "ASL VA event=av1-header pid=%ld context=%u surface=%u token=%lld original=%d show=%d header=0x%02x\n",
                    (long)getpid(), id, c->target, (long long)c->sequence+1,
                    c->av1_original_obus, c->av1_show_frame, *headers.frame);
        // A non-showable frame has no pixels to export from MediaCodec.
        reference_only=!c->av1_show_frame && !(*headers.frame&0x98);
        if (headers.sequence)
            c->av1_reference_syntax=av1_reference_syntax(headers.sequence,headers.sequence_size);
        // FFmpeg can redisplay a hidden reference without another VA submission.
        // Even with complete OBUs, MediaCodec needs a display request for its pixels.
        if (!c->av1_show_frame && !reference_only) {
            int slot=av1_show_reference_slot(&headers,c->av1_reference_syntax);
            if (slot>=0) {
                const uint8_t show[]={0x1a,1,0x88|(slot<<4)};
                if (sizeof(show)>c->unit.capacity-c->unit.size) return VA_STATUS_ERROR_ALLOCATION_FAILED;
                memcpy(c->unit.data+c->unit.size,show,sizeof(show));
                c->unit.size+=sizeof(show);
                av1_requested_reference=true;
            }
        }
    } else if (c->profile==VAProfileVP9Profile0 || c->profile==VAProfileVP9Profile2) {
        VAStatus status=vp9_output_reference(&c->unit,&reference_only);
        if (status) return status;
    } else if (c->profile!=VAProfileVVCMain10) {
        VAStatus status=asl_h264_prepend_parameters(&c->unit,&c->picture,c->profile,c->width,c->height);
        if (status) return status;
    }
    if (c->vvc_owner) {
        void (*bind)(void *, void (*)(void *, unsigned, int), void *, unsigned) =
            dlsym(RTLD_DEFAULT, "asl_vvc_register");
        if (bind) bind(c->vvc_owner, vvc_reset, ctx, id);
    }
    struct surface *s=&drv->surfaces[c->target];
    const bool undisplayed=c->profile==VAProfileAV1Profile0 && !c->av1_original_obus &&
        !c->av1_show_frame && !av1_requested_reference;
    if (s->allocation.fd>=0 && !s->capture_bound) {
        if (asl_decoder_bind_surface(c->decoder,s->slot,&s->allocation)<0)
            return VA_STATUS_ERROR_ALLOCATION_FAILED;
        s->capture_bound=true;
    }
    const bool needs_fence=drv->use_fences && s->keep_backing && !reference_only && !undisplayed;
    if (needs_fence && !c->fences_checked) {
        const int support=asl_decoder_check_fences(c->decoder,s->slot);
        if (support<0) return VA_STATUS_ERROR_OPERATION_FAILED;
        c->fences_supported=support==0;
        c->fences_checked=true;
    }
    const bool fenced=needs_fence && c->fences_supported;
    if (fenced && !drv->receiver_started) {
        if (pthread_create(&drv->receiver,NULL,receive_fenced_frames,drv))
            return VA_STATUS_ERROR_ALLOCATION_FAILED;
        drv->receiver_started=true;
    }
    int64_t token=++c->sequence;
    for (unsigned attempt=0;attempt<100;attempt++) {
        int rc=asl_h264_submit(c->decoder,&c->unit,token,fenced ? (int)s->slot : -1);
        if (!rc) {
            s->state=reference_only ? SURFACE_REFERENCE_ONLY : SURFACE_PENDING;
            s->av1_undisplayed=undisplayed;
            s->fenced=fenced;
            s->token=token;
            const VASurfaceID submitted=c->target;
            ++s->generation;
            trace_surface(drv,"submit",submitted);
            c->target=VA_INVALID_ID;
            // A client can sample a previously exported DMA-BUF without calling
            // back into VA. Complete AV1 display outputs in that backing before
            // the caller can publish them. Hidden reference-only frames cannot
            // produce an output until requested and must stay asynchronous.
            if (fenced) pthread_cond_signal(&drv->pending);
            if (!fenced && c->profile==VAProfileAV1Profile0 && s->keep_backing &&
                !c->av1_original_obus && s->state==SURFACE_PENDING &&
                !s->av1_undisplayed)
                return sync2(ctx,submitted,UINT64_C(2000000000));
            return VA_STATUS_SUCCESS;
        }
        if (rc<0 || receive_frame(drv,c)<0) return VA_STATUS_ERROR_DECODING_ERROR;
    }
    return VA_STATUS_ERROR_TIMEDOUT;
}
static VAStatus sync2(VADriverContextP ctx,VASurfaceID id,uint64_t timeout) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    if (id>=MAX_SURFACES || !drv->surfaces[id].state) return VA_STATUS_ERROR_INVALID_SURFACE;
    struct surface *s=&drv->surfaces[id];
    if (s->state==SURFACE_FAILED || s->state==SURFACE_REFERENCE_ONLY) return VA_STATUS_ERROR_DECODING_ERROR;
    if (s->state!=SURFACE_PENDING) return finish_readers(drv,id,timeout);
    struct context *c=&drv->contexts[s->owner-1];
    int (*vvc_eof)(void *) = dlsym(RTLD_DEFAULT, "asl_vvc_eof");
    if (c->profile == VAProfileVVCMain10 && !c->drain_requested && vvc_eof && vvc_eof(c->vvc_owner)) {
        fprintf(stderr, "ASL VVC drain after sequence %lld\n", (long long)c->sequence);
        VAStatus status=drain_context(drv,c,1);
        if (status) return status;
        c->drain_requested=1;
    }
    struct timespec start, now;
    clock_gettime(CLOCK_MONOTONIC,&start);
    while (s->state==SURFACE_PENDING) {
        if (receive_frame(drv,c)<0) return VA_STATUS_ERROR_DECODING_ERROR;
        clock_gettime(CLOCK_MONOTONIC,&now);
        int64_t elapsed=(now.tv_sec-start.tv_sec)*INT64_C(1000000000)+now.tv_nsec-start.tv_nsec;
        if (s->state==SURFACE_PENDING && (uint64_t)elapsed>=timeout) return VA_STATUS_ERROR_TIMEDOUT;
    }
    return s->state==SURFACE_READY ? VA_STATUS_SUCCESS : VA_STATUS_ERROR_INVALID_SURFACE;
}
static VAStatus sync_surface(VADriverContextP ctx,VASurfaceID id) {
    LOCK_DRIVER();
    trace_surface(ctx->pDriverData,"sync-in",id);
    VAStatus result=sync2(ctx,id,UINT64_C(2000000000));
    trace_surface(ctx->pDriverData,"sync-out",id);
    return result;
}
static VAStatus query_status(VADriverContextP ctx,VASurfaceID id,VASurfaceStatus *status) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    if (id>=MAX_SURFACES || !drv->surfaces[id].state) return VA_STATUS_ERROR_INVALID_SURFACE;
    VAStatus pending=finish_readers(drv,id,0);
    if (pending && pending!=VA_STATUS_ERROR_TIMEDOUT) return pending;
    *status=(pending || drv->surfaces[id].state==SURFACE_PENDING) ? VASurfaceRendering : VASurfaceReady;
    return VA_STATUS_SUCCESS;
}
static VAStatus export_surface(VADriverContextP ctx,VASurfaceID id,uint32_t type,uint32_t flags,void *desc) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    if (id>=MAX_SURFACES || !drv->surfaces[id].state) return VA_STATUS_ERROR_INVALID_SURFACE;
    struct surface *s=&drv->surfaces[id];
    if (s->state==SURFACE_FAILED || s->state==SURFACE_REFERENCE_ONLY) return VA_STATUS_ERROR_DECODING_ERROR;
    // The decoder may supply a different DMA-BUF when the pending frame completes.
    if (s->state==SURFACE_PENDING) {
        VAStatus status=sync2(ctx,id,UINT64_C(2000000000));
        if (status) return status;
    }
    if (drv->trace_raw)
        fprintf(stderr,"ASL RAW export %d token=%lld\n",s->raw_fd>=0,(long long)s->token);
    if (s->raw_fd<0 && ensure_backing(s)<0) return VA_STATUS_ERROR_ALLOCATION_FAILED;
    VAStatus status=asl_va_export_surface_format(s->raw_fd>=0 ? &s->raw_allocation : &s->allocation,
                                                pixel_format(s->format),type,flags,desc);
    // A client can import the allocated buffer before decoding and cache that import.
    if (status==VA_STATUS_SUCCESS) {
        if (s->raw_fd<0) s->keep_backing=true;
        trace_surface(drv,"export",id);
    }
    return status;
}
static const VAImageFormat nv12_format = {
    .fourcc = VA_FOURCC_NV12, .byte_order = VA_LSB_FIRST, .bits_per_pixel = 12
};

static const VAImageFormat p010_format = {
    .fourcc = VA_FOURCC_P010, .byte_order = VA_LSB_FIRST, .bits_per_pixel = 24
};

static VAStatus image_formats(VADriverContextP ctx, VAImageFormat *formats, int *count) {
    (void)ctx;
    formats[0] = nv12_format;
    formats[1] = p010_format;
    *count = 2;
    return VA_STATUS_SUCCESS;
}

static VAStatus create_image(VADriverContextP ctx, VAImageFormat *format, int w, int h, VAImage *image) {
    LOCK_DRIVER();
    struct driver *drv = ctx->pDriverData;
    if (format->fourcc != VA_FOURCC_NV12 && format->fourcc != VA_FOURCC_P010) return VA_STATUS_ERROR_INVALID_IMAGE_FORMAT;
    if (w <= 0 || h <= 0 || !fits_storage(w,h,format->fourcc==VA_FOURCC_P010 ? VA_RT_FORMAT_YUV420_10 : VA_RT_FORMAT_YUV420))
        return VA_STATUS_ERROR_INVALID_PARAMETER;
    unsigned pitch = ((w + 1) & ~1u) * (format->fourcc == VA_FOURCC_P010 ? 2 : 1);
    unsigned uv = pitch * h;
    unsigned size = uv + pitch * ((h + 1) / 2);
    for (unsigned i = 0; i < MAX_BUFFERS; i++) {
        if (drv->buffers[i].data) continue;
        void *data = calloc(1, size);
        if (!data) return VA_STATUS_ERROR_ALLOCATION_FAILED;
        drv->buffers[i] = (struct buffer){VA_INVALID_ID, size, 1, 1, VAImageBufferType, data};
        *image = (VAImage){.image_id=i, .buf=i, .format=format->fourcc == VA_FOURCC_P010 ? p010_format : nv12_format, .width=w, .height=h,
                           .data_size=size, .num_planes=2, .pitches={pitch,pitch}, .offsets={0,uv}};
        drv->images[i] = *image;
        return VA_STATUS_SUCCESS;
    }
    return VA_STATUS_ERROR_MAX_NUM_EXCEEDED;
}

static VAStatus derive_image(VADriverContextP ctx, VASurfaceID surface, VAImage *image) {
    LOCK_DRIVER();
    struct driver *drv = ctx->pDriverData;
    if (surface >= MAX_SURFACES || !drv->surfaces[surface].state) return VA_STATUS_ERROR_INVALID_SURFACE;
    struct surface *s = &drv->surfaces[surface];
    VAStatus status = sync_surface(ctx, surface);
    if (status != VA_STATUS_SUCCESS) return status;
    // A completed decode may replace the staging allocation with a raw lease.
    if (s->raw_fd<0 && ensure_backing(s)<0) return VA_STATUS_ERROR_ALLOCATION_FAILED;
    struct asl_nv12_surface *a = s->raw_fd>=0 ? &s->raw_allocation : &s->allocation;
    trace_surface(drv,"derive",surface);
    for (unsigned i = 0; i < MAX_BUFFERS; ++i) {
        struct buffer *b = &drv->buffers[i];
        if (b->data) continue;
        int fd = fcntl(a->fd, F_DUPFD_CLOEXEC, 0);
        if (fd < 0) return VA_STATUS_ERROR_ALLOCATION_FAILED;
        void *data = mmap(NULL, a->size, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
        if (data == MAP_FAILED) { close(fd); return VA_STATUS_ERROR_ALLOCATION_FAILED; }
        *b = (struct buffer){.owner=VA_INVALID_ID, .size=a->size, .capacity=1, .count=1,
                             .type=VAImageBufferType, .data=data, .derived=1, .fd=fd};
        *image = (VAImage){.image_id=i, .buf=i, .format=s->format == VA_RT_FORMAT_YUV420_10 ? p010_format : nv12_format, .width=s->width, .height=s->height,
                           .data_size=a->size, .num_planes=2, .pitches={a->stride,a->stride},
                           .offsets={0,a->uv_offset}};
        drv->images[i] = *image;
        return VA_STATUS_SUCCESS;
    }
    return VA_STATUS_ERROR_MAX_NUM_EXCEEDED;
}

static VAStatus acquire_handle(VADriverContextP ctx, VABufferID id, VABufferInfo *info) {
    LOCK_DRIVER();
    struct buffer *b = find_buffer(ctx,id);
    if (!b || !b->derived) return VA_STATUS_ERROR_INVALID_BUFFER;
    if (info->mem_type && info->mem_type != VA_SURFACE_ATTRIB_MEM_TYPE_DRM_PRIME)
        return VA_STATUS_ERROR_UNSUPPORTED_MEMORY_TYPE;
    if (!b->exports) {
        b->export_fd = fcntl(b->fd, F_DUPFD_CLOEXEC, 0);
        if (b->export_fd < 0) return VA_STATUS_ERROR_OPERATION_FAILED;
    }
    ++b->exports;
    *info = (VABufferInfo){.handle=b->export_fd, .type=b->type,
        .mem_type=VA_SURFACE_ATTRIB_MEM_TYPE_DRM_PRIME, .mem_size=b->size};
    return VA_STATUS_SUCCESS;
}

static VAStatus release_handle(VADriverContextP ctx, VABufferID id) {
    LOCK_DRIVER();
    struct buffer *b = find_buffer(ctx,id);
    if (!b || !b->exports) return VA_STATUS_ERROR_INVALID_BUFFER;
    if (!--b->exports) close(b->export_fd);
    return VA_STATUS_SUCCESS;
}

static VAStatus destroy_image(VADriverContextP ctx, VAImageID id) {
    LOCK_DRIVER();
    struct buffer *b = find_buffer(ctx, id);
    if (!b || b->type != VAImageBufferType) return VA_STATUS_ERROR_INVALID_IMAGE;
    return destroy_buffer(ctx, id);
}

static VAStatus get_image(VADriverContextP ctx, VASurfaceID surface, int x, int y,
                          unsigned w, unsigned h, VAImageID id) {
    LOCK_DRIVER();
    struct driver *drv = ctx->pDriverData;
    struct buffer *b = find_buffer(ctx, id);
    if (!b || b->type != VAImageBufferType) return VA_STATUS_ERROR_INVALID_IMAGE;
    if (surface >= MAX_SURFACES || !drv->surfaces[surface].state) return VA_STATUS_ERROR_INVALID_SURFACE;
    struct surface *s = &drv->surfaces[surface];
    VAImage *image = &drv->images[id];
    if (image->format.fourcc != pixel_format(s->format)) return VA_STATUS_ERROR_INVALID_IMAGE_FORMAT;
    if (x < 0 || y < 0 || (x & 1) || (y & 1) || w != image->width || h != image->height ||
        (unsigned)x + w > s->width || (unsigned)y + h > s->height)
        return VA_STATUS_ERROR_INVALID_PARAMETER;
    VAStatus status = sync_surface(ctx, surface);
    if (status != VA_STATUS_SUCCESS) return status;
    if (s->raw_fd<0 && ensure_backing(s)<0) return VA_STATUS_ERROR_ALLOCATION_FAILED;
    struct asl_nv12_surface *a = s->raw_fd>=0 ? &s->raw_allocation : &s->allocation;
    trace_surface(drv,"readback",surface);
    uint8_t *src = mmap(NULL, a->size, PROT_READ, MAP_SHARED, a->fd, 0);
    if (src == MAP_FAILED) return VA_STATUS_ERROR_OPERATION_FAILED;
    struct dma_buf_sync sync = {.flags=DMA_BUF_SYNC_START | DMA_BUF_SYNC_READ};
    if (ioctl(a->fd, DMA_BUF_IOCTL_SYNC, &sync) == 0) {
        for (unsigned plane = 0; plane < 2; plane++) {
            unsigned rows = plane ? (h + 1) / 2 : h;
            unsigned bytes = (plane ? ((w + 1) & ~1u) : w) * sample_bytes(s->format);
            const uint8_t *row = src + (plane ? a->uv_offset : 0) + (plane ? y/2 : y) * a->stride + x * sample_bytes(s->format);
            uint8_t *dest = (uint8_t *)b->data + image->offsets[plane];
            for (unsigned j = 0; j < rows; j++)
                memcpy(dest + j*image->pitches[plane], row + j*a->stride, bytes);
        }
        sync.flags = DMA_BUF_SYNC_END | DMA_BUF_SYNC_READ;
        if (ioctl(a->fd, DMA_BUF_IOCTL_SYNC, &sync)) status = VA_STATUS_ERROR_OPERATION_FAILED;
    } else status = VA_STATUS_ERROR_OPERATION_FAILED;
    munmap(src, a->size);
    return status;
}

static VAStatus terminate(VADriverContextP ctx) {
    struct driver *drv=ctx->pDriverData;
    if (drv->receiver_started) {
        pthread_mutex_lock(&drv->mutex);
        drv->stopping=true;
        pthread_cond_signal(&drv->pending);
        pthread_mutex_unlock(&drv->mutex);
        pthread_join(drv->receiver,NULL);
    }
    pthread_cond_destroy(&drv->pending);
    for (unsigned i=0;i<MAX_CONTEXTS;i++) if (find_context(drv,i)) destroy_context(ctx,i);
    for (unsigned i=0;i<MAX_SURFACES;i++) {
        struct surface *s=&drv->surfaces[i];
        if (!s->state) continue;
        if (s->raw_fd>=0) close(s->raw_fd);
        if (s->allocation.fd>=0) close(s->allocation.fd);
    }
    pthread_mutex_destroy(&drv->mutex);
    free(drv);
    return VA_STATUS_SUCCESS;
}

#include "va_required.inc"

#define DRIVER_SYMBOL_(major, minor) __vaDriverInit_##major##_##minor
#define DRIVER_SYMBOL(major, minor) DRIVER_SYMBOL_(major, minor)
VAStatus DRIVER_SYMBOL(VA_MAJOR_VERSION, VA_MINOR_VERSION)(VADriverContextP ctx) {
    ctx->pDriverData=calloc(1,sizeof(struct driver));
    if (!ctx->pDriverData) return VA_STATUS_ERROR_ALLOCATION_FAILED;
    pthread_mutexattr_t attr;
    pthread_mutexattr_init(&attr);
    pthread_mutexattr_settype(&attr, PTHREAD_MUTEX_RECURSIVE);
    struct driver *drv=ctx->pDriverData;
    pthread_mutex_init(&drv->mutex, &attr);
    pthread_cond_init(&drv->pending,NULL);
    const char *fences=getenv("ASL_VA_DECODE_FENCES");
    drv->use_fences=fences && !strcmp(fences,"1");
    const char *trace=getenv("ASL_VA_TRACE_RAW");
    drv->trace_raw=trace && !strcmp(trace,"1");
    trace=getenv("ASL_VA_TRACE_SURFACE");
    drv->trace_surface=trace && !strcmp(trace,"1");
    pthread_mutexattr_destroy(&attr);
    ctx->version_major=VA_MAJOR_VERSION; ctx->version_minor=VA_MINOR_VERSION;
    ctx->max_profiles=sizeof(profiles)/sizeof(*profiles); ctx->max_entrypoints=2;
    ctx->max_attributes=1; ctx->max_image_formats=2; ctx->max_subpic_formats=1; ctx->str_vendor="ASL MediaCodec H.264";
    struct VADriverVTable *v=ctx->vtable;
    v->vaQueryProcessingRate=processing_rate;
    v->vaTerminate=terminate;
    v->vaQueryConfigProfiles=query_profiles; v->vaQueryConfigEntrypoints=query_entries;
    v->vaGetConfigAttributes=get_attrs; v->vaCreateConfig=create_config;
    v->vaDestroyConfig=destroy_config; v->vaQueryConfigAttributes=query_config;
    v->vaCreateSurfaces=create_legacy_surfaces; v->vaCreateSurfaces2=create_surfaces;
    v->vaDestroySurfaces=destroy_surfaces; v->vaQuerySurfaceAttributes=query_surfaces;
    v->vaCreateContext=create_context; v->vaDestroyContext=destroy_context;
    v->vaCreateBuffer=create_buffer; v->vaBufferSetNumElements=buffer_elements;
    v->vaBufferInfo=buffer_info;
    v->vaMapBuffer=map_buffer; v->vaUnmapBuffer=unmap_buffer; v->vaDestroyBuffer=destroy_buffer;
    v->vaBeginPicture=begin; v->vaRenderPicture=render; v->vaEndPicture=end;
    v->vaSyncBuffer=sync_buffer;
    v->vaSyncSurface=sync_surface; v->vaSyncSurface2=sync2;
    v->vaQuerySurfaceStatus=query_status; v->vaExportSurfaceHandle=export_surface;
    v->vaAcquireBufferHandle=acquire_handle; v->vaReleaseBufferHandle=release_handle;
    v->vaQueryImageFormats=image_formats;
    v->vaSetImagePalette = unsupported_SetImagePalette;
    v->vaPutImage = unsupported_PutImage;
    v->vaCreateSubpicture = unsupported_CreateSubpicture;
    v->vaDestroySubpicture = unsupported_DestroySubpicture;
    v->vaSetSubpictureImage = unsupported_SetSubpictureImage;
    v->vaSetSubpictureChromakey = unsupported_SetSubpictureChromakey;
    v->vaSetSubpictureGlobalAlpha = unsupported_SetSubpictureGlobalAlpha;
    v->vaAssociateSubpicture = unsupported_AssociateSubpicture;
    v->vaDeassociateSubpicture = unsupported_DeassociateSubpicture;
    v->vaCreateImage=create_image; v->vaDeriveImage=derive_image;
    v->vaDestroyImage=destroy_image; v->vaGetImage=get_image;
    v->vaQuerySubpictureFormats=subpicture_formats; v->vaQueryDisplayAttributes=display_attributes;
    v->vaGetDisplayAttributes=display_get_set; v->vaSetDisplayAttributes=display_get_set;
    return VA_STATUS_SUCCESS;
}
