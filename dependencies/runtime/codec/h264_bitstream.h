/* SPDX-License-Identifier: Apache-2.0 */
#ifndef ASL_H264_BITSTREAM_H
#define ASL_H264_BITSTREAM_H

#include <stddef.h>
#include <va/va.h>

/* Annex B output. PPS id is zero. Reference defaults come from the caller. */
size_t dmd_h264_build_sps_nalu(const VAPictureParameterBufferH264 *picture,
                               VAProfile profile, unsigned int width, unsigned int height,
                               unsigned char *out, size_t capacity);
size_t dmd_h264_build_pps_nalu(const VAPictureParameterBufferH264 *picture,
                               const VAIQMatrixBufferH264 *iq, int have_iq,
                               const VASliceParameterBufferH264 *slice,
                               unsigned int default_l0, unsigned int default_l1,
                               unsigned char *out, size_t capacity);
size_t dmd_h264_build_pps_nalu_id(const VAPictureParameterBufferH264 *,
                                  const VAIQMatrixBufferH264 *, int,
                                  const VASliceParameterBufferH264 *,
                                  unsigned int pps_id, unsigned int l0, unsigned int l1,
                                  unsigned char *, size_t);
#endif
