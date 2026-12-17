#ifndef DROIDDECK_VENC_PROTO_H
#define DROIDDECK_VENC_PROTO_H

#include <stdint.h>

#define VENC_PIPE_DEPTH 4
#define VENC_MAX_BUFFERS 16
#define VDEC_MAX_SURFACES 128

enum venc_msg { VENC_CONFIG = 1, VENC_FRAME = 2, VENC_DONE = 3, VENC_BITRATE = 4, VENC_TOUCH = 5, VDEC_CONFIG = 6, VDEC_CAPTURE = 7, VDEC_PACKET = 8, VDEC_RESULT = 9, VDEC_SUBMIT = 10, VDEC_RECEIVE = 11, VDEC_DRAIN = 12, VDEC_FLUSH = 13, VDEC_EVENT = 14, VDEC_PEEK = 15, VDEC_RECEIVE_PENDING = 16, VDEC_CONFIG_SURFACE = 17, VDEC_RAW_GET = 18, VDEC_RAW_RELEASE = 19, VDEC_SUBMIT_FENCED = 20, VDEC_TRY_RECEIVE_PENDING = 21, VDEC_CHECK_FENCES = 22, VENC_CONFIG_VA = 24, VENC_FRAME_DMABUF = 25, VENC_CONFIG_VA_SURFACE = 26, VENC_CONFIG_VA_BORROW = 27, VENC_FRAME_PIPELINE = 28 };
enum venc_touch_action { VENC_TOUCH_DOWN = 0, VENC_TOUCH_MOVE = 1, VENC_TOUCH_UP = 2 };
enum venc_codec { VENC_H264 = 0, VENC_HEVC = 1, VDEC_HEVC_MAIN10 = 2, VDEC_VP9_PROFILE0 = 3, VDEC_VP9_PROFILE2 = 4, VDEC_AV1_MAIN8 = 5, VDEC_AV1_MAIN10 = 6, VDEC_VVC_MAIN10 = 7, VDEC_H264_HIGH10 = 8 };

struct venc_config {
    uint32_t type;
    uint32_t codec;
    uint32_t width, height, stride, rows;
    uint32_t fps_num, fps_den;
    uint32_t bitrate, peak_bitrate, vbr;
    uint32_t gop;
    int32_t profile, level;
    uint32_t inputs, outputs;
    uint32_t input_size, output_size;
};

// The VA client must use the hardware component whose capabilities were advertised.
struct venc_va_config {
    struct venc_config config;
    char component[128];
};

struct venc_frame {
    uint32_t type;
    uint32_t input, output;
    uint32_t bytes;
    uint32_t keyframe;
    int64_t pts_us;
};

struct venc_dmabuf {
    struct venc_frame frame;
    uint32_t stride, uv_offset;
};

struct venc_done {
    uint32_t type;
    int32_t status;
    uint32_t bytes;
    uint32_t keyframe;
};

struct venc_bitrate {
    uint32_t type;
    uint32_t bitrate;
};

struct venc_touch {
    uint32_t type;
    uint32_t action;
    uint32_t x, y;
};

// VDEC_CONFIG_SURFACE allows a Surface output with the submit/receive protocol.
// Capture stride is in bytes. 10-bit decoder configurations deliver P010; 8-bit configurations deliver NV12.
struct vdec_config {
    uint32_t type;
    uint32_t codec;
    uint32_t width, height;
    uint32_t stride, rows;
    uint32_t bitstreams, bitstream_size;
};

struct vdec_capture {
    uint32_t type;
    uint32_t index;
    uint32_t size;
};

struct vdec_packet {
    uint32_t type;
    uint32_t input, bytes, capture;
    int64_t pts_us;
};

struct vdec_result {
    uint32_t type;
    int32_t status;
    uint32_t frame;
};

// VDEC_SUBMIT_FENCED uses capture as the slot whose backing needs a write fence.
struct vdec_receive {
    uint32_t type;
    uint32_t capture;
};

struct vdec_receive_pending {
    uint32_t type;
    int64_t tokens[VDEC_MAX_SURFACES]; // Zero means no pending picture in this capture slot.
    uint8_t keep_backing[VDEC_MAX_SURFACES]; // The client already holds the allocated DMA-BUF.
};

struct vdec_raw_layout { int32_t status; uint32_t stride, uv_offset, size; };
enum vdec_event_flags { VDEC_EVENT_FRAME = 1, VDEC_EVENT_EOS = 2 };
struct vdec_event {
    uint32_t type;
    int32_t status; // 0: processed, 1: retry, -1: error
    uint32_t flags;
    uint32_t reserved;
    int64_t pts_us;
};

#endif
