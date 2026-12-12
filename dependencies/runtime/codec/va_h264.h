#ifndef ASL_VA_H264_H
#define ASL_VA_H264_H

#include <va/va.h>
#include "decode_client.h"

struct asl_h264_access_unit {
    uint8_t *data;
    size_t capacity;
    size_t size;
    int partial_slice;
    int pps_id, default_l0, default_l1, idr;
};

VAStatus asl_h264_note_slices(struct asl_h264_access_unit *, const VAPictureParameterBufferH264 *,
                              const VASliceParameterBufferH264 *, size_t, const void *, size_t);
VAStatus asl_h264_prepend_parameters(struct asl_h264_access_unit *, const VAPictureParameterBufferH264 *,
                                    VAProfile, unsigned int width, unsigned int height);
void asl_h264_reset(struct asl_h264_access_unit *unit);
// Start an access unit with reconstructed SPS and PPS. Reference counts are PPS defaults.
VAStatus asl_h264_write_parameters(struct asl_h264_access_unit *unit,
                                  const VAPictureParameterBufferH264 *picture,
                                  const VASliceParameterBufferH264 *slice,
                                  VAProfile profile, unsigned int width, unsigned int height,
                                  unsigned int default_l0, unsigned int default_l1);
// Append an already encoded SPS, PPS or other complete NAL.
VAStatus asl_h264_append_nal(struct asl_h264_access_unit *unit, const void *data, size_t size);
// Offsets are relative to this slice-data buffer. Call in VA submission order.
VAStatus asl_h264_append_slices(struct asl_h264_access_unit *unit,
                               const VASliceParameterBufferH264 *slices, size_t count,
                               const void *data, size_t size);
int asl_h264_submit(asl_decoder *decoder, struct asl_h264_access_unit *unit, int64_t pts_us, int fenced_slot);

#endif
