#define _GNU_SOURCE
#include <pthread.h>
#include <stdbool.h>
#include <va/va_backend.h>
#include <va/va_dec_hevc.h>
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

enum { MAX_SURFACES = VDEC_MAX_SURFACES, MAX_CONTEXTS = 8, MAX_BUFFERS = 256, MIN_DIMENSION = 16, MAX_DIMENSION = 4096, PACKET_CAPACITY = 8 * 1024 * 1024 };
enum { SURFACE_FREE, SURFACE_IDLE, SURFACE_PENDING, SURFACE_READY, SURFACE_FAILED };
static const VAProfile profiles[] = {VAProfileH264ConstrainedBaseline, VAProfileH264Main, VAProfileH264High, VAProfileHEVCMain, VAProfileHEVCMain10};
static unsigned rt_format(VAProfile p) {
    return p == VAProfileHEVCMain10 ? VA_RT_FORMAT_YUV420_10 : VA_RT_FORMAT_YUV420;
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
    int raw_fd;
    bool keep_backing;
    struct asl_nv12_surface allocation;
    struct asl_nv12_surface raw_allocation;
};
enum { ASL_HEVC_PARAMETER_BUFFER = 0x41534c01 };
unsigned vaASLHEVCParameterBufferV1(void) { return ASL_HEVC_PARAMETER_BUFFER; }

struct context {
    asl_decoder *decoder;
    VAProfile profile;
    VASurfaceID surfaces[VDEC_MAX_SURFACES];
    unsigned width, height;
    VASurfaceID target;
    int64_t sequence;
    struct asl_h264_access_unit unit;
    VAPictureParameterBufferH264 picture;
    VAPictureParameterBufferHEVC hevc_picture;
    int have_picture;
    unsigned hevc_parameters;
    int drain_requested;
    VAStatus drain_status;
    void *slices;
    size_t slice_count;
};
struct buffer {
    unsigned owner, size, count, capacity;
    VABufferType type;
    void *data;
    int derived, fd, export_fd;
    unsigned exports, maps;
};
struct driver {
    pthread_mutex_t mutex;
    int trace_raw;
    struct surface surfaces[MAX_SURFACES];
    struct context contexts[MAX_CONTEXTS];
    struct buffer buffers[MAX_BUFFERS];
    VAImage images[MAX_BUFFERS];
};

/* libva callers can submit pictures while a filter downloads a preceding frame.
 * Nested VA operations share the same context and decoder socket. */
static void unlock_driver(pthread_mutex_t **lock) { pthread_mutex_unlock(*lock); }
#define LOCK_DRIVER()     pthread_mutex_t *lock __attribute__((cleanup(unlock_driver))) =         &((struct driver *)ctx->pDriverData)->mutex;     pthread_mutex_lock(lock)
static unsigned profile_count(void) {
    const char *experimental=getenv("ASL_EXPERIMENTAL_HEVC_VA");
    return experimental && !strcmp(experimental,"1") ? sizeof(profiles)/sizeof(*profiles) : 3;
}
static VAStatus query_profiles(VADriverContextP ctx, VAProfile *out, int *count) {
    (void)ctx;
    *count = profile_count();
    memcpy(out, profiles, *count * sizeof(*profiles));
    return VA_STATUS_SUCCESS;
}
static int config_for(VAProfile profile) {
    for (unsigned i = 0; i < profile_count(); ++i)
        if (profiles[i] == profile) return i;
    return -1;
}
static int valid_config(VAConfigID id) { return id < profile_count(); }
static VAStatus query_entries(VADriverContextP ctx, VAProfile p, VAEntrypoint *out, int *count) {
    (void)ctx;
    if (config_for(p)<0) return VA_STATUS_ERROR_UNSUPPORTED_PROFILE;
    *out=VAEntrypointVLD; *count=1;
    return VA_STATUS_SUCCESS;
}
static VAStatus get_attrs(VADriverContextP ctx, VAProfile p, VAEntrypoint e, VAConfigAttrib *a, int count) {
    (void)ctx;
    if (config_for(p)<0) return VA_STATUS_ERROR_UNSUPPORTED_PROFILE;
    if (e!=VAEntrypointVLD) return VA_STATUS_ERROR_UNSUPPORTED_ENTRYPOINT;
    for (int i=0;i<count;i++) {
        switch (a[i].type) {
        case VAConfigAttribRTFormat: a[i].value=rt_format(p); break;
        case VAConfigAttribMaxPictureWidth:
        case VAConfigAttribMaxPictureHeight: a[i].value=MAX_DIMENSION; break;
        default: a[i].value=VA_ATTRIB_NOT_SUPPORTED; break;
        }
    }
    return VA_STATUS_SUCCESS;
}
static VAStatus create_config(VADriverContextP ctx, VAProfile p, VAEntrypoint e, VAConfigAttrib *a, int count, VAConfigID *id) {
    (void)ctx;
    int config=config_for(p);
    if (config<0) return VA_STATUS_ERROR_UNSUPPORTED_PROFILE;
    if (e!=VAEntrypointVLD) return VA_STATUS_ERROR_UNSUPPORTED_ENTRYPOINT;
    for (int i=0;i<count;i++)
        if (a[i].type!=VAConfigAttribRTFormat || a[i].value!=rt_format(p))
            return VA_STATUS_ERROR_ATTR_NOT_SUPPORTED;
    *id=config;
    return VA_STATUS_SUCCESS;
}
static VAStatus destroy_config(VADriverContextP ctx, VAConfigID id) {
    (void)ctx;
    return valid_config(id) ? VA_STATUS_SUCCESS : VA_STATUS_ERROR_INVALID_CONFIG;
}
static VAStatus query_config(VADriverContextP ctx, VAConfigID id, VAProfile *p, VAEntrypoint *e, VAConfigAttrib *a, int *count) {
    (void)ctx;
    if (!valid_config(id)) return VA_STATUS_ERROR_INVALID_CONFIG;
    *p=profiles[id]; *e=VAEntrypointVLD; *count=1;
    a[0]=(VAConfigAttrib){VAConfigAttribRTFormat,rt_format(*p)};
    return VA_STATUS_SUCCESS;
}
static VAStatus query_surfaces(VADriverContextP ctx, VAConfigID id, VASurfaceAttrib *a, unsigned *count) {
    (void)ctx;
    if (!valid_config(id)) return VA_STATUS_ERROR_INVALID_CONFIG;
    const VASurfaceAttrib supported[] = {
        {VASurfaceAttribPixelFormat,VA_SURFACE_ATTRIB_GETTABLE|VA_SURFACE_ATTRIB_SETTABLE,
            {.type=VAGenericValueTypeInteger,.value.i=pixel_format(rt_format(profiles[id]))}},
        {VASurfaceAttribMinWidth,VA_SURFACE_ATTRIB_GETTABLE,{.type=VAGenericValueTypeInteger,.value.i=MIN_DIMENSION}},
        {VASurfaceAttribMinHeight,VA_SURFACE_ATTRIB_GETTABLE,{.type=VAGenericValueTypeInteger,.value.i=MIN_DIMENSION}},
        {VASurfaceAttribMaxWidth,VA_SURFACE_ATTRIB_GETTABLE,{.type=VAGenericValueTypeInteger,.value.i=MAX_DIMENSION}},
        {VASurfaceAttribMaxHeight,VA_SURFACE_ATTRIB_GETTABLE,{.type=VAGenericValueTypeInteger,.value.i=MAX_DIMENSION}},
    };
    unsigned n=sizeof(supported)/sizeof(*supported);
    if (a && *count<n) { *count=n; return VA_STATUS_ERROR_MAX_NUM_EXCEEDED; }
    if (a) memcpy(a,supported,sizeof(supported));
    *count=n;
    return VA_STATUS_SUCCESS;
}
static VAStatus create_surfaces(VADriverContextP ctx, unsigned format, unsigned w, unsigned h,
                                VASurfaceID *ids, unsigned count, VASurfaceAttrib *a, unsigned attrs) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    if (format!=VA_RT_FORMAT_YUV420 && format!=VA_RT_FORMAT_YUV420_10) return VA_STATUS_ERROR_UNSUPPORTED_RT_FORMAT;
    if (w<MIN_DIMENSION || h<MIN_DIMENSION || (w|h)&1 || w>MAX_DIMENSION || h>MAX_DIMENSION) return VA_STATUS_ERROR_INVALID_PARAMETER;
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
            struct asl_nv12_surface allocation;
            if (asl_nv12_allocate(w,h,(w*sample_bytes(format)+63)&~63u,(h+15)&~15u,&allocation)<0) {
                while(n) {
                    struct surface *s=&drv->surfaces[ids[--n]];
                    close(s->allocation.fd);
                    s->state=SURFACE_FREE;
                }
                return VA_STATUS_ERROR_ALLOCATION_FAILED;
            }
            drv->surfaces[i]=(struct surface){.width=w,.height=h,.format=format,.state=SURFACE_IDLE,.raw_fd=-1,.allocation=allocation};
            ids[n++]=i;
        }
    if (n==count) return VA_STATUS_SUCCESS;
    while(n) {
        struct surface *s=&drv->surfaces[ids[--n]];
        if (s->raw_fd>=0) close(s->raw_fd);
        close(s->allocation.fd);
        s->state=SURFACE_FREE;
    }
    return VA_STATUS_ERROR_MAX_NUM_EXCEEDED;
}
static VAStatus create_legacy_surfaces(VADriverContextP ctx,int w,int h,int fmt,int n,VASurfaceID *ids) {
    if (w<0 || h<0 || n<0) return VA_STATUS_ERROR_INVALID_PARAMETER;
    return create_surfaces(ctx,fmt,w,h,ids,n,NULL,0);
}
static VAStatus destroy_surfaces(VADriverContextP ctx, VASurfaceID *ids, int count) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    for (int i=0;i<count;i++) {
        if (ids[i]>=MAX_SURFACES || !drv->surfaces[ids[i]].state) return VA_STATUS_ERROR_INVALID_SURFACE;
        struct surface *s=&drv->surfaces[ids[i]];
        if (s->owner && (s->state==SURFACE_PENDING || drv->contexts[s->owner-1].target==ids[i]))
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
        if (s->raw_fd>=0) close(s->raw_fd);
        close(s->allocation.fd);
        s->state=SURFACE_FREE;
    }
    return VA_STATUS_SUCCESS;
}
static struct context *find_context(struct driver *drv, VAContextID id) {
    return id < MAX_CONTEXTS && drv->contexts[id].decoder ? &drv->contexts[id] : NULL;
}
static VAStatus create_context(VADriverContextP ctx, VAConfigID config, int w, int h, int flags,
                               VASurfaceID *ids, int count, VAContextID *id) {
    LOCK_DRIVER();
    (void)flags;
    struct driver *drv=ctx->pDriverData;
    if (!valid_config(config)) return VA_STATUS_ERROR_INVALID_CONFIG;
    if (w<MIN_DIMENSION || h<MIN_DIMENSION || w>MAX_DIMENSION || h>MAX_DIMENSION || (w|h)&1 || count<0 || count>VDEC_MAX_SURFACES)
        return VA_STATUS_ERROR_INVALID_PARAMETER;
    const char *socket=getenv("DD_VENC_SOCKET");
    if (!socket || !*socket) return VA_STATUS_ERROR_OPERATION_FAILED;
    unsigned i=0;
    while (i<MAX_CONTEXTS && drv->contexts[i].decoder) i++;
    if (i==MAX_CONTEXTS) return VA_STATUS_ERROR_MAX_NUM_EXCEEDED;
    for (int j=0;j<count;j++) {
        if (ids[j]>=MAX_SURFACES || !drv->surfaces[ids[j]].state || drv->surfaces[ids[j]].owner)
            return VA_STATUS_ERROR_INVALID_SURFACE;
    }
    unsigned char *packet=malloc(PACKET_CAPACITY);
    if (!packet) return VA_STATUS_ERROR_ALLOCATION_FAILED;
    VAProfile profile=profiles[config];
    unsigned bytes=sample_bytes(rt_format(profile));
    unsigned codec=profile==VAProfileHEVCMain10 ? VDEC_HEVC_MAIN10 :
                   profile==VAProfileHEVCMain ? VENC_HEVC : VENC_H264;
    asl_decoder *decoder=asl_decoder_open(socket,w,h,(w*bytes+63)&~63u,(h+15)&~15u,PACKET_CAPACITY,codec);
    if (!decoder) { free(packet); return VA_STATUS_ERROR_OPERATION_FAILED; }
    drv->contexts[i]=(struct context){.decoder=decoder,.width=w,.height=h,.target=VA_INVALID_ID,
        .profile=profiles[config],.unit={.data=packet,.capacity=PACKET_CAPACITY}};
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
VAStatus vaASLDrainDecodeV1(VADisplay display, VAContextID id) {
    if (!display) return VA_STATUS_ERROR_INVALID_DISPLAY;
    VADriverContextP ctx = ((VADisplayContextP)display)->pDriverContext;
    LOCK_DRIVER();
    struct driver *drv = ctx->pDriverData;
    struct context *c = find_context(drv, id);
    if (!c) return VA_STATUS_ERROR_INVALID_CONTEXT;
    if (c->drain_requested) return c->drain_status;
    if (c->target != VA_INVALID_ID) return VA_STATUS_ERROR_OPERATION_FAILED;
    c->drain_requested = 1;
    c->drain_status = drain_context(drv, c, 1);
    if (c->drain_status) discard_pending_surfaces(drv, c);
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
    if (!c->drain_requested) (void)drain_context(drv, c, 0);
    if (asl_decoder_flush(c->decoder)) return VA_STATUS_ERROR_DECODING_ERROR;
    discard_pending_surfaces(drv, c);
    c->target = VA_INVALID_ID;
    c->have_picture = 0;
    c->slice_count = 0;
    c->drain_requested = 0;
    asl_h264_reset(&c->unit);
    return VA_STATUS_SUCCESS;
}

static VAStatus destroy_context(VADriverContextP ctx, VAContextID id) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    struct context *c=find_context(drv,id);
    if (!c) return VA_STATUS_ERROR_INVALID_CONTEXT;
    if (!c->drain_requested) (void)drain_context(drv, c, 0);
    for (unsigned i=0;i<VDEC_MAX_SURFACES;i++) {
        if (!c->surfaces[i]) continue;
        struct surface *s=&drv->surfaces[c->surfaces[i]-1];
        // Completed frames can still be exported after their context is destroyed.
        // The surface owns its DMA-BUF FD until reuse or surface destruction.
        s->owner=0;
        if (s->state == SURFACE_PENDING) s->state = SURFACE_FAILED;
    }
    for (unsigned i=0;i<MAX_BUFFERS;i++) if (drv->buffers[i].data && drv->buffers[i].owner==id) {
        free(drv->buffers[i].data);
        drv->buffers[i].data=NULL;
    }
    asl_decoder_close(c->decoder);
    free(c->unit.data);
    free(c->slices);
    memset(c,0,sizeof(*c));
    return VA_STATUS_SUCCESS;
}
static VAStatus create_buffer(VADriverContextP ctx, VAContextID id, VABufferType type, unsigned size,
                              unsigned count, void *data, VABufferID *out) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    if (!find_context(drv,id)) return VA_STATUS_ERROR_INVALID_CONTEXT;
    if (!size || !count || count>PACKET_CAPACITY/size) return VA_STATUS_ERROR_INVALID_PARAMETER;
    for (unsigned i=0;i<MAX_BUFFERS;i++) if (!drv->buffers[i].data) {
        void *copy=calloc(count,size);
        if (!copy) return VA_STATUS_ERROR_ALLOCATION_FAILED;
        if (data) memcpy(copy,data,(size_t)size*count);
        drv->buffers[i]=(struct buffer){id,size,count,count,type,copy};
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
static VAStatus map_buffer(VADriverContextP ctx,VABufferID id,void **data) {
    LOCK_DRIVER();
    struct buffer *b=find_buffer(ctx,id);
    if (!b) return VA_STATUS_ERROR_INVALID_BUFFER;
    if (b->derived && !b->maps) {
        struct dma_buf_sync sync = {.flags=DMA_BUF_SYNC_START | DMA_BUF_SYNC_RW};
        if (ioctl(b->fd, DMA_BUF_IOCTL_SYNC, &sync)) return VA_STATUS_ERROR_OPERATION_FAILED;
    }
    if (b->derived) ++b->maps;
    *data=b->data;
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
    if (b->derived) {
        if (b->exports || b->maps) return VA_STATUS_ERROR_SURFACE_BUSY;
        munmap(b->data,b->size);
        close(b->fd);
    } else free(b->data);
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

static VAStatus begin(VADriverContextP ctx,VAContextID id,VASurfaceID target) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    struct context *c=find_context(drv,id);
    if (!c) return VA_STATUS_ERROR_INVALID_CONTEXT;
    if (c->drain_requested) return VA_STATUS_ERROR_OPERATION_FAILED;
    if (target>=MAX_SURFACES || !drv->surfaces[target].state) return VA_STATUS_ERROR_INVALID_SURFACE;
    struct surface *s=&drv->surfaces[target];
    if (s->owner && s->owner!=id+1) return VA_STATUS_ERROR_SURFACE_BUSY;
    if (s->state==SURFACE_PENDING) {
        VAStatus status=sync2(ctx,target,UINT64_C(2000000000));
        if (status) return status;
    }
    if (s->format != rt_format(c->profile)) return VA_STATUS_ERROR_UNSUPPORTED_RT_FORMAT;
    const int previously_bound = s->owner != 0;
    if (!s->owner) {
        unsigned slot=0;
        while (slot<VDEC_MAX_SURFACES && c->surfaces[slot]) slot++;
        if (slot==VDEC_MAX_SURFACES) return VA_STATUS_ERROR_MAX_NUM_EXCEEDED;
        if (asl_decoder_bind_surface(c->decoder,slot,&s->allocation)<0) return VA_STATUS_ERROR_ALLOCATION_FAILED;
        s->slot=slot;
        s->owner=id+1;
        c->surfaces[slot]=target+1;
    }
    if (s->raw_fd>=0) {
        if (previously_bound && asl_decoder_release_raw(c->decoder,s->slot)<0)
            return VA_STATUS_ERROR_OPERATION_FAILED;
        if (drv->trace_raw) fprintf(stderr,"ASL RAW release slot=%u token=%lld\n",s->slot,(long long)s->token);
        close(s->raw_fd);
        s->raw_fd=-1;
    }
    c->target=target; c->have_picture=0; c->hevc_parameters=0; c->slice_count=0;
    asl_h264_reset(&c->unit);
    return VA_STATUS_SUCCESS;
}
static VAStatus render(VADriverContextP ctx,VAContextID id,VABufferID *ids,int count) {
    LOCK_DRIVER();
    struct context *c=find_context(ctx->pDriverData,id);
    if (!c || c->target==VA_INVALID_ID) return VA_STATUS_ERROR_INVALID_CONTEXT;
    const int hevc=c->profile==VAProfileHEVCMain || c->profile==VAProfileHEVCMain10;
    const size_t slice_size=hevc ? sizeof(VASliceParameterBufferHEVC) : sizeof(VASliceParameterBufferH264);
    for (int i=0;i<count;i++) {
        struct buffer *b=find_buffer(ctx,ids[i]);
        if (!b || b->owner!=id) return VA_STATUS_ERROR_INVALID_BUFFER;
        switch((unsigned)b->type) {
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
            c->have_picture=1;
            break;
        case VAIQMatrixBufferType:
            break;
        case VASliceParameterBufferType: {
            if (b->size!=slice_size || !b->count ||
                c->slice_count+b->count>PACKET_CAPACITY/slice_size)
                return VA_STATUS_ERROR_INVALID_PARAMETER;
            size_t total=c->slice_count+b->count;
            void *p=realloc(c->slices,total*slice_size);
            if (!p) return VA_STATUS_ERROR_ALLOCATION_FAILED;
            c->slices=p;
            memcpy((uint8_t *)c->slices+c->slice_count*slice_size,b->data,b->count*slice_size);
            c->slice_count=total;
            break;
        }
        case VASliceDataBufferType: {
            if (!c->have_picture || !c->slice_count) return VA_STATUS_ERROR_INVALID_PARAMETER;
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
static int receive_frame(struct driver *drv,struct context *c) {
    int64_t tokens[VDEC_MAX_SURFACES] = {0};
    uint8_t keep_backing[VDEC_MAX_SURFACES] = {0};
    for (unsigned i=0;i<VDEC_MAX_SURFACES;i++) {
        if (!c->surfaces[i]) continue;
        struct surface *s=&drv->surfaces[c->surfaces[i]-1];
        if (s->state==SURFACE_PENDING) {
            tokens[i]=s->token;
            keep_backing[i]=s->keep_backing;
        }
    }
    struct asl_decode_frame frame;
    int result=asl_decoder_receive_pending(c->decoder,tokens,keep_backing,&frame);
    if (result || !(frame.flags&VDEC_EVENT_FRAME))
        return result ? result : ((frame.flags & VDEC_EVENT_EOS) ? -1 : 1);
    for (unsigned i=0;i<VDEC_MAX_SURFACES;i++) {
        if (tokens[i] && tokens[i]==frame.pts_us) {
            struct surface *s=&drv->surfaces[c->surfaces[i]-1];
            if (frame.raw) {
                s->raw_allocation=s->allocation;
                s->raw_fd=asl_decoder_get_raw(c->decoder,i,&s->raw_allocation);
                if (s->raw_fd<0) return -1;
                if (drv->trace_raw) fprintf(stderr,"ASL RAW lease slot=%u token=%lld\n",i,(long long)s->token);
            }
            s->state=SURFACE_READY;
            return 0;
        }
    }
    return -1;
}
static VAStatus end(VADriverContextP ctx,VAContextID id) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    struct context *c=find_context(drv,id);
    if (!c || c->target==VA_INVALID_ID) return VA_STATUS_ERROR_INVALID_CONTEXT;
    if (!c->unit.size || c->slice_count) return VA_STATUS_ERROR_INVALID_PARAMETER;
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
    } else {
        VAStatus status=asl_h264_prepend_parameters(&c->unit,&c->picture,c->profile,c->width,c->height);
        if (status) return status;
    }
    int64_t token=++c->sequence;
    for (unsigned attempt=0;attempt<100;attempt++) {
        int rc=asl_h264_submit(c->decoder,&c->unit,token);
        if (!rc) {
            struct surface *s=&drv->surfaces[c->target];
            s->state=SURFACE_PENDING; s->token=token; c->target=VA_INVALID_ID;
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
    if (s->state==SURFACE_FAILED) return VA_STATUS_ERROR_DECODING_ERROR;
    if (s->state!=SURFACE_PENDING) return VA_STATUS_SUCCESS;
    struct context *c=&drv->contexts[s->owner-1];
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
    return sync2(ctx,id,UINT64_C(2000000000));
}
static VAStatus query_status(VADriverContextP ctx,VASurfaceID id,VASurfaceStatus *status) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    if (id>=MAX_SURFACES || !drv->surfaces[id].state) return VA_STATUS_ERROR_INVALID_SURFACE;
    *status=drv->surfaces[id].state==SURFACE_PENDING ? VASurfaceRendering : VASurfaceReady;
    return VA_STATUS_SUCCESS;
}
static VAStatus export_surface(VADriverContextP ctx,VASurfaceID id,uint32_t type,uint32_t flags,void *desc) {
    LOCK_DRIVER();
    struct driver *drv=ctx->pDriverData;
    if (id>=MAX_SURFACES || !drv->surfaces[id].state) return VA_STATUS_ERROR_INVALID_SURFACE;
    struct surface *s=&drv->surfaces[id];
    if (s->state==SURFACE_FAILED) return VA_STATUS_ERROR_DECODING_ERROR;
    // The decoder may supply a different DMA-BUF when the pending frame completes.
    if (s->state==SURFACE_PENDING) {
        VAStatus status=sync2(ctx,id,UINT64_C(2000000000));
        if (status) return status;
    }
    if (drv->trace_raw)
        fprintf(stderr,"ASL RAW export %d token=%lld\n",s->raw_fd>=0,(long long)s->token);
    VAStatus status=asl_va_export_surface_format(s->raw_fd>=0 ? &s->raw_allocation : &s->allocation,
                                                pixel_format(s->format),type,flags,desc);
    // A client can import the allocated buffer before decoding and cache that import.
    if (status==VA_STATUS_SUCCESS && s->raw_fd<0) s->keep_backing=true;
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
    if (w <= 0 || h <= 0 || w > MAX_DIMENSION || h > MAX_DIMENSION)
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
    struct asl_nv12_surface *a = s->raw_fd>=0 ? &s->raw_allocation : &s->allocation;
    VAStatus status = sync_surface(ctx, surface);
    if (status != VA_STATUS_SUCCESS) return status;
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
    struct asl_nv12_surface *a = s->raw_fd>=0 ? &s->raw_allocation : &s->allocation;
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
    for (unsigned i=0;i<MAX_CONTEXTS;i++) if (drv->contexts[i].decoder) destroy_context(ctx,i);
    for (unsigned i=0;i<MAX_SURFACES;i++) {
        struct surface *s=&drv->surfaces[i];
        if (!s->state) continue;
        if (s->raw_fd>=0) close(s->raw_fd);
        close(s->allocation.fd);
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
    const char *trace=getenv("ASL_VA_TRACE_RAW");
    drv->trace_raw=trace && !strcmp(trace,"1");
    pthread_mutexattr_destroy(&attr);
    ctx->version_major=VA_MAJOR_VERSION; ctx->version_minor=VA_MINOR_VERSION;
    ctx->max_profiles=sizeof(profiles)/sizeof(*profiles); ctx->max_entrypoints=1;
    ctx->max_attributes=1; ctx->max_image_formats=2; ctx->max_subpic_formats=1; ctx->str_vendor="ASL MediaCodec H.264";
    struct VADriverVTable *v=ctx->vtable;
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
