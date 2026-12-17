// Included by va_driver.c, sharing its context lock and buffer ownership checks.
#include <sys/socket.h>
#include <sys/un.h>
#include <errno.h>
#include <va/va_enc_h264.h>
#include <va/va_enc_hevc.h>

static bool encode_reply(int fd, struct venc_done *done) {
    ssize_t n;
    do n=recv(fd,done,sizeof(*done),MSG_TRUNC); while (n<0 && errno==EINTR);
    return n==sizeof(*done) && done->type==VENC_DONE && !done->status;
}

static bool encode_send(int sock, void *data, size_t size, int fd, struct venc_done *done) {
    union { struct cmsghdr align; char bytes[CMSG_SPACE(sizeof(int))]; } control={0};
    struct iovec io={data,size};
    struct msghdr msg={.msg_iov=&io,.msg_iovlen=1,.msg_control=control.bytes,.msg_controllen=sizeof(control.bytes)};
    struct cmsghdr *h=CMSG_FIRSTHDR(&msg);
    h->cmsg_level=SOL_SOCKET;
    h->cmsg_type=SCM_RIGHTS;
    h->cmsg_len=CMSG_LEN(sizeof(fd));
    memcpy(CMSG_DATA(h),&fd,sizeof(fd));
    ssize_t n;
    do n=sendmsg(sock,&msg,MSG_NOSIGNAL); while (n<0 && errno==EINTR);
    return n==(ssize_t)size && (!done || encode_reply(sock,done));
}

static bool encode_open(struct encoder *e, const char *name) {
    struct sockaddr_un addr={.sun_family=AF_UNIX};
    const char *path=getenv("DD_VENC_SOCKET");
    if (!path || strlen(path)>=sizeof(addr.sun_path)) return false;
    strcpy(addr.sun_path,path);
    struct venc_va_config req={.config=e->cfg};
    const char *surface=getenv("ASL_VA_ENCODE_SURFACE");
    // A session override permits A/B tests without changing player configuration.
    if (!surface) surface=getenv(e->cfg.codec==VENC_H264 ? "ASL_VA_AVC_SURFACE" :
        e->cfg.profile==2 ? "ASL_VA_HEVC10_SURFACE" : "ASL_VA_HEVC_SURFACE");
    if (surface && !strcmp(surface,"1") && !(e->cfg.stride%4))
        req.config.type=VENC_CONFIG_VA_SURFACE;
    const char *borrow=getenv("ASL_VA_ENCODE_BORROW");
    if (req.config.type==VENC_CONFIG_VA_SURFACE && borrow && !strcmp(borrow,"1"))
        req.config.type=VENC_CONFIG_VA_BORROW;
    if (!name || strlen(name)>=sizeof(req.component)) return false;
    strcpy(req.component,name);
    int sock=socket(AF_UNIX,SOCK_SEQPACKET|SOCK_CLOEXEC,0);
    if (sock<0) return false;
    struct timeval timeout={.tv_sec=5};
    int fd=memfd_create("asl-coded-output",MFD_CLOEXEC);
    void *out=MAP_FAILED;
    struct venc_done done;
    const char *async=getenv("ASL_VA_ENCODE_ASYNC");
    e->piped=req.config.type==VENC_CONFIG_VA_BORROW && (!async || strcmp(async,"0"));
    const char *prefetch=getenv("ASL_VA_ENCODE_PREFETCH");
    e->prefetch=e->piped && prefetch && !strcmp(prefetch,"1");
    if (e->piped) req.config.output_size*=VENC_PIPE_DEPTH;
    size_t size=req.config.output_size;
    if (fd>=0 && !ftruncate(fd,size) &&
        !setsockopt(sock,SOL_SOCKET,SO_RCVTIMEO,&timeout,sizeof(timeout)) &&
        !connect(sock,(struct sockaddr *)&addr,sizeof(addr)))
        out=mmap(NULL,size,PROT_READ,MAP_SHARED,fd,0);
    bool ok=out!=MAP_FAILED && encode_send(sock,&req,sizeof(req),fd,&done);
    if (fd>=0) close(fd);
    if (!ok) {
        if (out!=MAP_FAILED) munmap(out,size);
        close(sock);
        return false;
    }
    e->socket=sock;
    e->output=out;
    return true;
}

static VAStatus encode_params(VADriverContextP ctx, VAContextID id, struct encoder *e,
                              VABufferID *ids, int count) {
    struct venc_config cfg=e->cfg;
    for (int i=0;i<count;i++) {
        struct buffer *b=find_buffer(ctx,ids[i]);
        if (!b || b->owner!=id) return VA_STATUS_ERROR_INVALID_BUFFER;
        if (cfg.codec==VENC_HEVC && b->type==VAEncSequenceParameterBufferType) {
            const VAEncSequenceParameterBufferHEVC *s=b->data;
            unsigned depth=cfg.profile==2 ? 2 : 0;
            if (b->size<sizeof(*s) || s->ip_period>1 || s->seq_fields.bits.chroma_format_idc!=1 ||
                s->seq_fields.bits.bit_depth_luma_minus8!=depth ||
                s->seq_fields.bits.bit_depth_chroma_minus8!=depth) return VA_STATUS_ERROR_INVALID_PARAMETER;
            cfg.gop=s->intra_idr_period ? s->intra_idr_period : s->intra_period;
            if (s->bits_per_second) cfg.bitrate=s->bits_per_second;
            if (s->vui_num_units_in_tick && s->vui_time_scale) {
                cfg.fps_num=s->vui_num_units_in_tick;
                cfg.fps_den=s->vui_time_scale;
            }
        } else if (cfg.codec==VENC_HEVC && b->type==VAEncPictureParameterBufferType) {
            const VAEncPictureParameterBufferHEVC *p=b->data;
            if (b->size<sizeof(*p)) return VA_STATUS_ERROR_INVALID_BUFFER;
            e->coded=p->coded_buf;
            e->key=p->pic_fields.bits.idr_pic_flag;
        } else if (b->type==VAEncSequenceParameterBufferType) {
            const VAEncSequenceParameterBufferH264 *s=b->data;
            if (b->size<sizeof(*s) || s->ip_period>1 || s->bit_depth_luma_minus8 ||
                s->bit_depth_chroma_minus8) return VA_STATUS_ERROR_INVALID_PARAMETER;
            cfg.gop=s->intra_idr_period ? s->intra_idr_period : s->intra_period;
            if (s->bits_per_second) cfg.bitrate=s->bits_per_second;
            if (s->num_units_in_tick && s->time_scale) {
                cfg.fps_num=s->num_units_in_tick*2;
                cfg.fps_den=s->time_scale;
            }
        } else if (b->type==VAEncPictureParameterBufferType) {
            const VAEncPictureParameterBufferH264 *p=b->data;
            if (b->size<sizeof(*p)) return VA_STATUS_ERROR_INVALID_BUFFER;
            e->coded=p->coded_buf;
            e->key=p->pic_fields.bits.idr_pic_flag;
        } else if (b->type==VAEncMiscParameterBufferType) {
            const VAEncMiscParameterBuffer *m=b->data;
            if (b->size<sizeof(*m)) return VA_STATUS_ERROR_INVALID_BUFFER;
            if (m->type==VAEncMiscParameterTypeRateControl) {
                const VAEncMiscParameterRateControl *r=(void *)m->data;
                if (b->size<sizeof(*m)+sizeof(*r)) return VA_STATUS_ERROR_INVALID_BUFFER;
                cfg.bitrate=r->bits_per_second;
            } else if (m->type==VAEncMiscParameterTypeFrameRate) {
                const VAEncMiscParameterFrameRate *r=(void *)m->data;
                if (b->size<sizeof(*m)+sizeof(*r)) return VA_STATUS_ERROR_INVALID_BUFFER;
                cfg.fps_den=r->framerate&65535;
                cfg.fps_num=(r->framerate>>16) ?: 1;
            }
        } else if (b->type!=VAEncSliceParameterBufferType) return VA_STATUS_ERROR_UNSUPPORTED_BUFFERTYPE;
    }
    if (e->socket>=0 && (cfg.bitrate!=e->cfg.bitrate ||
        (uint64_t)cfg.fps_num*e->cfg.fps_den!=(uint64_t)e->cfg.fps_num*cfg.fps_den))
        return VA_STATUS_ERROR_INVALID_PARAMETER;
    e->cfg=cfg;
    return VA_STATUS_SUCCESS;
}

static VAStatus encode_frame(VADriverContextP ctx, VAContextID id, struct context *c, struct surface *s) {
    struct encoder *e=c->encoder;
    struct buffer *b=find_buffer(ctx,e->coded);
    if (!b || b->owner!=id || b->type!=VAEncCodedBufferType) return VA_STATUS_ERROR_INVALID_BUFFER;
    struct driver *drv=ctx->pDriverData;
    if (e->broken) return VA_STATUS_ERROR_ENCODING_ERROR;
    if (e->count) {
        VAStatus status=finish_jobs(drv,e,e->coded,VA_INVALID_ID,UINT64_MAX);
        if (status) return status;
        if (e->count==VENC_PIPE_DEPTH) {
            status=finish_jobs(drv,e,e->jobs[e->head].coded,VA_INVALID_ID,UINT64_MAX);
            if (status) return status;
        }
    }
    b->segment=(VACodedBufferSegment){0};
    struct venc_config *cfg=&e->cfg;
    if (e->socket<0) {
        cfg->width=s->width;
        cfg->stride=s->width*sample_bytes(s->format);
        cfg->height=cfg->rows=s->height;
        cfg->input_size=(uint64_t)cfg->stride*s->height*3/2;
        if (!cfg->fps_num || !cfg->fps_den || cfg->bitrate<500000 || cfg->bitrate>INT32_MAX ||
            !fits_codec(codec_caps(c->profile,true),s->width,s->height) ||
            !encode_open(e,encoder_name(c->profile))) return VA_STATUS_ERROR_ENCODING_ERROR;
    }
    if (cfg->width!=s->width || cfg->height!=s->height) return VA_STATUS_ERROR_INVALID_SURFACE;
    if (s->raw_fd<0 && ensure_backing(s)<0) return VA_STATUS_ERROR_ALLOCATION_FAILED;
    const struct asl_nv12_surface *a=s->raw_fd>=0 ? &s->raw_allocation : &s->allocation;
    if (a->stride<cfg->stride || (uint64_t)a->stride*s->height>a->uv_offset ||
        a->uv_offset+(uint64_t)a->stride*(s->height/2-1)+cfg->stride>a->size || a->size>UINT32_MAX)
        return VA_STATUS_ERROR_INVALID_SURFACE;
    // Queue entries pin the input and coded buffer until synchronization.
    struct venc_dmabuf f={.frame={.type=VENC_FRAME_DMABUF,.bytes=a->size,.keyframe=e->key,
        .pts_us=c->sequence*1000000LL*cfg->fps_num/cfg->fps_den},
        .stride=a->stride,.uv_offset=a->uv_offset};
    struct venc_done done;
    trace_surface(ctx->pDriverData,"encode-send",c->target);
    if (((struct driver *)ctx->pDriverData)->trace_surface) f.frame.input=0x54524345;
    if (e->piped) {
        unsigned slot=(e->head+e->count)%VENC_PIPE_DEPTH;
        f.frame.type=VENC_FRAME_PIPELINE;
        f.frame.output=slot;
        if (!encode_send(e->socket,&f,sizeof f,a->fd,NULL)) return VA_STATUS_ERROR_ENCODING_ERROR;
        e->jobs[slot]=(struct encode_job){e->coded,c->target};
        e->count++;
        c->sequence++;
        return VA_STATUS_SUCCESS;
    }
    if (!encode_send(e->socket,&f,sizeof(f),a->fd,&done) ||
        !done.bytes || done.bytes>cfg->output_size || done.bytes>b->storage_bytes)
        return VA_STATUS_ERROR_ENCODING_ERROR;
    memcpy(b->data,e->output,done.bytes);
    b->segment=(VACodedBufferSegment){.size=done.bytes,.buf=b->data};
    c->sequence++;
    return VA_STATUS_SUCCESS;
}
