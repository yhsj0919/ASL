#define _GNU_SOURCE
#include "decode_client.h"
#include "venc_proto.h"
#include <errno.h>
#include <fcntl.h>
#include <linux/dma-heap.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <sys/un.h>
#include <unistd.h>

struct asl_decoder {
    int socket;
    int surfaces[VDEC_MAX_SURFACES];
    struct vdec_config config;
    void *bitstream;
    size_t surface_size;
};

static int invalid(int error) {
    errno = error;
    return -1;
}

static int send_message(int sock, const void *data, size_t size, int fd) {
    struct iovec payload = { (void *)data, size };
    union { struct cmsghdr alignment; char bytes[CMSG_SPACE(sizeof(int))]; } control = {0};
    struct msghdr message = { .msg_iov = &payload, .msg_iovlen = 1 };
    if (fd >= 0) {
        message.msg_control = control.bytes;
        message.msg_controllen = sizeof(control.bytes);
        struct cmsghdr *header = CMSG_FIRSTHDR(&message);
        header->cmsg_level = SOL_SOCKET;
        header->cmsg_type = SCM_RIGHTS;
        header->cmsg_len = CMSG_LEN(sizeof(fd));
        memcpy(CMSG_DATA(header), &fd, sizeof(fd));
    }
    ssize_t sent;
    do { sent = sendmsg(sock, &message, MSG_NOSIGNAL); } while (sent < 0 && errno == EINTR);
    if (sent < 0) return -1;
    return (size_t)sent == size ? 0 : invalid(EPROTO);
}

static int receive_message(int sock, void *reply, size_t size) {
    ssize_t received;
    do { received = recv(sock, reply, size, MSG_TRUNC); } while (received < 0 && errno == EINTR);
    if (received < 0) return -1;
    return (size_t)received == size ? 0 : invalid(received ? EPROTO : ECONNRESET);
}

static int request(asl_decoder *decoder, const void *data, size_t size, struct vdec_event *event) {
    if (send_message(decoder->socket, data, size, -1) < 0 ||
        receive_message(decoder->socket, event, sizeof(*event)) < 0) return -1;
    if (event->type != VDEC_EVENT || event->status < -1 || event->status > 1) return invalid(EPROTO);
    return event->status < 0 ? invalid(EIO) : event->status;
}

void asl_decoder_close(asl_decoder *decoder) {
    if (!decoder) return;
    if (decoder->bitstream != MAP_FAILED) munmap(decoder->bitstream, decoder->config.bitstream_size);
    for (uint32_t i = 0; i < VDEC_MAX_SURFACES; ++i)
        if (decoder->surfaces[i] >= 0) close(decoder->surfaces[i]);
    if (decoder->socket >= 0) close(decoder->socket);
    free(decoder);
}

asl_decoder *asl_decoder_open(const char *path, uint32_t width, uint32_t height,
                              uint32_t stride, uint32_t rows, uint32_t packet_capacity, uint32_t codec) {
    struct sockaddr_un address = { .sun_family = AF_UNIX };
    uint64_t plane = (uint64_t)stride * rows;
    if (!path || !*path || strlen(path) >= sizeof(address.sun_path) || !width || !height ||
        stride < width || rows < height || stride % 2 || rows % 2 || !packet_capacity ||
        plane > UINT32_MAX || plane + plane / 2 > UINT32_MAX) {
        errno = EINVAL;
        return NULL;
    }
    asl_decoder *decoder = calloc(1, sizeof(*decoder));
    if (!decoder) return NULL;
    decoder->bitstream = MAP_FAILED;
    decoder->socket = -1;
    decoder->config = (struct vdec_config){ VDEC_CONFIG_SURFACE, codec, width, height, stride, rows, 1, packet_capacity };
    decoder->surface_size = plane + plane / 2;
    for (uint32_t i = 0; i < VDEC_MAX_SURFACES; ++i) decoder->surfaces[i] = -1;

    strcpy(address.sun_path, path);
    decoder->socket = socket(AF_UNIX, SOCK_SEQPACKET | SOCK_CLOEXEC, 0);
    if (decoder->socket < 0) goto failed;
    const struct timeval timeout = { .tv_sec = 5 };
    if (setsockopt(decoder->socket, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout)) < 0 ||
        setsockopt(decoder->socket, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof(timeout)) < 0 ||
        connect(decoder->socket, (struct sockaddr *)&address, sizeof(address)) < 0) goto failed;

    int bitstream = memfd_create("asl-bitstream", MFD_CLOEXEC);
    if (bitstream < 0) goto failed;
    if (!ftruncate(bitstream, packet_capacity))
        decoder->bitstream = mmap(NULL, packet_capacity, PROT_READ | PROT_WRITE, MAP_SHARED, bitstream, 0);
    struct vdec_result reply;
    int result = decoder->bitstream == MAP_FAILED ? -1 :
        send_message(decoder->socket, &decoder->config, sizeof(decoder->config), bitstream);
    int error = errno;
    close(bitstream);
    if (result < 0) { errno = error; goto failed; }
    if (receive_message(decoder->socket, &reply, sizeof(reply)) < 0) goto failed;
    if (reply.type != VDEC_RESULT || reply.status) { errno = EIO; goto failed; }
    return decoder;

failed:
    error = errno;
    asl_decoder_close(decoder);
    errno = error;
    return NULL;
}

int asl_nv12_allocate(uint32_t width, uint32_t height, uint32_t stride, uint32_t rows,
                      struct asl_nv12_surface *surface) {
    uint64_t plane = (uint64_t)stride * rows;
    if (!width || !height || stride<width || rows<height || (rows&1) ||
        plane>UINT32_MAX || plane+plane/2>UINT32_MAX) return invalid(EINVAL);
    int heap = open("/dev/dma_heap/system", O_RDONLY | O_CLOEXEC);
    if (heap < 0) return -1;
    struct dma_heap_allocation_data allocation = {
        .len = plane + plane / 2, .fd_flags = O_RDWR | O_CLOEXEC
    };
    int result = ioctl(heap, DMA_HEAP_IOCTL_ALLOC, &allocation);
    int error = errno;
    close(heap);
    if (result < 0) return invalid(error);
    *surface = (struct asl_nv12_surface){allocation.fd, width, height, stride, rows, plane, allocation.len};
    return 0;
}

int asl_decoder_bind_surface(asl_decoder *decoder, uint32_t index, const struct asl_nv12_surface *surface) {
    if (index >= VDEC_MAX_SURFACES || surface->size != decoder->surface_size ||
        surface->stride != decoder->config.stride || surface->rows != decoder->config.rows)
        return invalid(EINVAL);
    int fd = fcntl(surface->fd, F_DUPFD_CLOEXEC, 0);
    if (fd < 0) return -1;
    const struct vdec_capture capture = { VDEC_CAPTURE, index, decoder->surface_size };
    if (send_message(decoder->socket, &capture, sizeof(capture), fd) < 0) {
        int error = errno;
        close(fd);
        return invalid(error);
    }
    if (decoder->surfaces[index] >= 0) close(decoder->surfaces[index]);
    decoder->surfaces[index] = fd;
    return 0;
}

int asl_decoder_unbind_surface(asl_decoder *decoder, uint32_t index) {
    if (index >= VDEC_MAX_SURFACES) return invalid(EINVAL);
    if (decoder->surfaces[index] < 0) return 0;
    const struct vdec_capture release = { VDEC_CAPTURE, index, 0 };
    if (send_message(decoder->socket,&release,sizeof(release),-1)<0) return -1;
    close(decoder->surfaces[index]);
    decoder->surfaces[index]=-1;
    return 0;
}
int asl_decoder_surface(asl_decoder *decoder, uint32_t index, struct asl_nv12_surface *surface) {
    if (index >= VDEC_MAX_SURFACES || !surface) return invalid(EINVAL);
    struct vdec_config c = decoder->config;
    if (decoder->surfaces[index] < 0) {
        struct asl_nv12_surface allocation;
        if (asl_nv12_allocate(c.width,c.height,c.stride,c.rows,&allocation)<0) return -1;
        int result=asl_decoder_bind_surface(decoder,index,&allocation);
        int error=errno;
        close(allocation.fd);
        if (result<0) return invalid(error);
    }
    int fd = fcntl(decoder->surfaces[index], F_DUPFD_CLOEXEC, 0);
    if (fd < 0) return -1;
    *surface = (struct asl_nv12_surface){fd,c.width,c.height,c.stride,c.rows,
        (size_t)c.stride*c.rows,decoder->surface_size};
    return 0;
}

int asl_decoder_check_fences(asl_decoder *decoder, uint32_t index) {
    const struct vdec_receive query = { VDEC_CHECK_FENCES, index };
    struct vdec_event event;
    return request(decoder, &query, sizeof(query), &event);
}
int asl_decoder_submit(asl_decoder *decoder, const void *data, size_t size, int64_t pts_us, int fenced_slot) {
    if (!data || !size || size > decoder->config.bitstream_size) return invalid(EINVAL);
    memcpy(decoder->bitstream, data, size);
    const struct vdec_packet packet = {
        fenced_slot < 0 ? VDEC_SUBMIT : VDEC_SUBMIT_FENCED, 0, size,
        fenced_slot < 0 ? 0 : (uint32_t)fenced_slot, pts_us
    };
    struct vdec_event event;
    return request(decoder, &packet, sizeof(packet), &event);
}

int asl_decoder_peek(asl_decoder *decoder, struct asl_decode_frame *frame) {
    if (!frame) return invalid(EINVAL);
    const uint32_t message = VDEC_PEEK;
    struct vdec_event event;
    int result = request(decoder, &message, sizeof(message), &event);
    if (result == 0) *frame = (struct asl_decode_frame){ event.pts_us, event.flags };
    return result;
}

int asl_decoder_receive(asl_decoder *decoder, uint32_t index, struct asl_decode_frame *frame) {
    if (index >= VDEC_MAX_SURFACES || decoder->surfaces[index] < 0 || !frame) return invalid(EINVAL);
    const struct vdec_receive receive = { VDEC_RECEIVE, index };
    struct vdec_event event;
    int result = request(decoder, &receive, sizeof(receive), &event);
    if (result == 0) *frame = (struct asl_decode_frame){ event.pts_us, event.flags };
    return result;
}

int asl_decoder_receive_pending(asl_decoder *decoder, const int64_t *tokens, const uint8_t *keep_backing, bool nonblocking,
                                struct asl_decode_frame *frame) {
    struct vdec_receive_pending message = {.type = nonblocking ? VDEC_TRY_RECEIVE_PENDING : VDEC_RECEIVE_PENDING};
    memcpy(message.tokens, tokens, sizeof(message.tokens));
    memcpy(message.keep_backing, keep_backing, sizeof(message.keep_backing));
    struct vdec_event event;
    int result = request(decoder, &message, sizeof(message), &event);
    if (result == 0) *frame = (struct asl_decode_frame){event.pts_us, event.flags, event.reserved};
    return result;
}

static int control(asl_decoder *decoder, uint32_t type) {
    struct vdec_event event;
    return request(decoder, &type, sizeof(type), &event);
}

int asl_decoder_drain(asl_decoder *decoder) { return control(decoder, VDEC_DRAIN); }
int asl_decoder_flush(asl_decoder *decoder) { return control(decoder, VDEC_FLUSH); }

int asl_decoder_get_raw(asl_decoder *decoder, uint32_t slot, struct asl_nv12_surface *surface) {
    const struct vdec_receive request = { VDEC_RAW_GET, slot };
    if (send_message(decoder->socket,&request,sizeof(request),-1)<0) return -1;
    struct vdec_raw_layout layout={.status=-1};
    int fd=-1;
    struct iovec iov={&layout,sizeof(layout)};
    union { struct cmsghdr align; char bytes[CMSG_SPACE(sizeof(int))]; } control={0};
    struct msghdr msg={.msg_iov=&iov,.msg_iovlen=1,.msg_control=control.bytes,.msg_controllen=sizeof(control.bytes)};
    ssize_t got;
    do { got=recvmsg(decoder->socket,&msg,MSG_CMSG_CLOEXEC); } while(got<0 && errno==EINTR);
    struct cmsghdr *c=CMSG_FIRSTHDR(&msg);
    if (got>0 && c && c->cmsg_level==SOL_SOCKET && c->cmsg_type==SCM_RIGHTS && c->cmsg_len==CMSG_LEN(sizeof(fd)))
        memcpy(&fd,CMSG_DATA(c),sizeof(fd));
    if (got!=sizeof(layout) || layout.status || !layout.stride || (msg.msg_flags&(MSG_TRUNC|MSG_CTRUNC))) {
        if (fd>=0) close(fd);
        return -1;
    }
    surface->fd=fd;
    surface->stride=layout.stride;
    surface->uv_offset=layout.uv_offset;
    surface->rows=layout.uv_offset/layout.stride;
    surface->size=layout.size;
    return fd;
}
int asl_decoder_release_raw(asl_decoder *decoder,uint32_t slot) {
    const struct vdec_receive request={VDEC_RAW_RELEASE,slot};
    return send_message(decoder->socket,&request,sizeof(request),-1);
}