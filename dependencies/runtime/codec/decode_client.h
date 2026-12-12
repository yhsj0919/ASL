#ifndef ASL_DECODE_CLIENT_H
#define ASL_DECODE_CLIENT_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct asl_decoder asl_decoder;

struct asl_nv12_surface {
    int fd; // Caller owns the duplicated descriptor.
    uint32_t width, height, stride, rows;
    size_t uv_offset, size;
};

struct asl_decode_frame {
    int64_t pts_us;
    uint32_t flags; // VDEC_EVENT_FRAME and VDEC_EVENT_EOS.
    uint32_t raw;
};

// Operations return 0 on success, 1 when the caller should retry, or -1 with errno.
asl_decoder *asl_decoder_open(const char *socket_path, uint32_t width, uint32_t height,
                              uint32_t stride, uint32_t rows, uint32_t packet_capacity, uint32_t codec);
void asl_decoder_close(asl_decoder *decoder);
int asl_nv12_allocate(uint32_t width, uint32_t height, uint32_t stride, uint32_t rows, struct asl_nv12_surface *surface);
int asl_decoder_bind_surface(asl_decoder *decoder, uint32_t index, const struct asl_nv12_surface *surface);
int asl_decoder_unbind_surface(asl_decoder *decoder, uint32_t index);
int asl_decoder_surface(asl_decoder *decoder, uint32_t index, struct asl_nv12_surface *surface);
int asl_decoder_check_fences(asl_decoder *decoder, uint32_t index);
int asl_decoder_submit(asl_decoder *decoder, const void *data, size_t size, int64_t pts_us, int fenced_slot);
/* Inspect the next frame before choosing its capture surface. */
int asl_decoder_peek(asl_decoder *decoder, struct asl_decode_frame *frame);
int asl_decoder_receive(asl_decoder *decoder, uint32_t index, struct asl_decode_frame *frame);
int asl_decoder_receive_pending(asl_decoder *decoder, const int64_t *tokens, const uint8_t *keep_backing, bool nonblocking,
                                struct asl_decode_frame *frame);
int asl_decoder_get_raw(asl_decoder *, uint32_t, struct asl_nv12_surface *);
int asl_decoder_release_raw(asl_decoder *, uint32_t);
int asl_decoder_drain(asl_decoder *decoder);
int asl_decoder_flush(asl_decoder *decoder);

#ifdef __cplusplus
}
#endif
#endif
