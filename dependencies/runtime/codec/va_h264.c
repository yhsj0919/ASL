#include "va_h264.h"
#include "h264_bitstream.h"
#include <errno.h>
#include <string.h>

static const uint8_t start_code[] = {0, 0, 0, 1};

void asl_h264_reset(struct asl_h264_access_unit *unit) {
    unit->size = 0;
    unit->partial_slice = 0;
    unit->pps_id = unit->default_l0 = unit->default_l1 = -1;
    unit->idr = 0;
}

static VAStatus append(struct asl_h264_access_unit *unit, const void *data, size_t size, int start) {
    size_t prefix = start ? sizeof(start_code) : 0;
    size_t space = unit->capacity - unit->size;
    if (prefix > space || size > space - prefix) return VA_STATUS_ERROR_ALLOCATION_FAILED;
    if (start) {
        memcpy(unit->data + unit->size, start_code, prefix);
        unit->size += prefix;
    }
    memcpy(unit->data + unit->size, data, size);
    unit->size += size;
    return VA_STATUS_SUCCESS;
}

VAStatus asl_h264_write_parameters(struct asl_h264_access_unit *unit,
                                  const VAPictureParameterBufferH264 *picture,
                                  const VASliceParameterBufferH264 *slice,
                                  VAProfile profile, unsigned int width, unsigned int height,
                                  unsigned int default_l0, unsigned int default_l1) {
    if (unit->size || unit->partial_slice || !picture || !slice || !width || !height)
        return VA_STATUS_ERROR_INVALID_PARAMETER;

    size_t sps = dmd_h264_build_sps_nalu(picture, profile, width, height,
                                       unit->data, unit->capacity);
    if (!sps) return VA_STATUS_ERROR_ALLOCATION_FAILED;

    size_t pps = dmd_h264_build_pps_nalu(picture, NULL, 0, slice, default_l0, default_l1,
                                       unit->data + sps, unit->capacity - sps);
    if (!pps) return VA_STATUS_ERROR_ALLOCATION_FAILED;

    unit->size = sps + pps;
    return VA_STATUS_SUCCESS;
}

VAStatus asl_h264_append_nal(struct asl_h264_access_unit *unit, const void *data, size_t size) {
    if (unit->partial_slice || !data || !size) return VA_STATUS_ERROR_INVALID_PARAMETER;
    return append(unit, data, size, 1);
}

VAStatus asl_h264_append_slices(struct asl_h264_access_unit *unit,
                              const VASliceParameterBufferH264 *slices, size_t count,
                              const void *data, size_t size) {
    if (!slices || !count || !data) return VA_STATUS_ERROR_INVALID_PARAMETER;
    struct asl_h264_access_unit next = *unit;
    for (size_t i = 0; i < count; ++i) {
        const VASliceParameterBufferH264 *slice = &slices[i];
        const size_t offset = slice->slice_data_offset;
        const size_t length = slice->slice_data_size;
        if (!length || offset > size || length > size - offset)
            return VA_STATUS_ERROR_INVALID_PARAMETER;

        const uint32_t kind = slice->slice_data_flag;
        const int start = kind == VA_SLICE_DATA_FLAG_ALL || kind == VA_SLICE_DATA_FLAG_BEGIN;
        if (!start && kind != VA_SLICE_DATA_FLAG_MIDDLE && kind != VA_SLICE_DATA_FLAG_END)
            return VA_STATUS_ERROR_INVALID_PARAMETER;
        if (start == next.partial_slice) return VA_STATUS_ERROR_INVALID_PARAMETER;
        VAStatus status = append(&next, (const uint8_t *)data + offset, length, start);
        if (status != VA_STATUS_SUCCESS) return status;
        next.partial_slice = kind == VA_SLICE_DATA_FLAG_BEGIN || kind == VA_SLICE_DATA_FLAG_MIDDLE;
    }
    *unit = next;
    return VA_STATUS_SUCCESS;
}

int asl_h264_submit(asl_decoder *decoder, struct asl_h264_access_unit *unit, int64_t pts_us, int fenced_slot) {
    if (unit->partial_slice) {
        errno = EINVAL;
        return -1;
    }
    int result = asl_decoder_submit(decoder, unit->data, unit->size, pts_us, fenced_slot);
    if (result == 0) asl_h264_reset(unit);
    return result;
}

struct slice_reader {
    const uint8_t *data;
    size_t remaining;
    unsigned byte, bits, zeros;
    int invalid;
};

static unsigned read_bits(struct slice_reader *r, unsigned count) {
    unsigned value = 0;
    while (count--) {
        if (!r->bits) {
            if (!r->remaining) {
                r->invalid = 1;
                return 0;
            }
            r->byte = *r->data++;
            --r->remaining;
            if (r->zeros == 2 && r->byte == 3) {
                r->zeros = 0;
                if (!r->remaining) {
                    r->invalid = 1;
                    return 0;
                }
                r->byte = *r->data++;
                --r->remaining;
            }
            r->zeros = r->byte ? 0 : r->zeros + 1;
            r->bits = 8;
        }
        value = (value << 1) | ((r->byte >> --r->bits) & 1);
    }
    return value;
}

static unsigned read_ue(struct slice_reader *r) {
    unsigned leading = 0;
    while (!read_bits(r, 1)) {
        if (r->invalid || ++leading == 32) {
            r->invalid = 1;
            return 0;
        }
    }
    return ((1u << leading) - 1) + read_bits(r, leading);
}

static int note_default(int *target, unsigned value) {
    if (value > 31 || (*target >= 0 && (unsigned)*target != value)) return 0;
    *target = value;
    return 1;
}

VAStatus asl_h264_note_slices(struct asl_h264_access_unit *unit,
                              const VAPictureParameterBufferH264 *p,
                              const VASliceParameterBufferH264 *slices, size_t count,
                              const void *data, size_t size) {
    for (size_t i = 0; i < count; ++i) {
        const VASliceParameterBufferH264 *s = &slices[i];
        if (s->slice_data_flag == VA_SLICE_DATA_FLAG_MIDDLE ||
            s->slice_data_flag == VA_SLICE_DATA_FLAG_END) continue;
        size_t offset = s->slice_data_offset, length = s->slice_data_size;
        if (length < 2 || offset > size || length > size - offset) return VA_STATUS_ERROR_INVALID_PARAMETER;
        const uint8_t *nal = (const uint8_t *)data + offset;
        unsigned nal_type = nal[0] & 31;
        if (nal_type != 1 && nal_type != 5) return VA_STATUS_ERROR_INVALID_PARAMETER;
        struct slice_reader r = {.data = nal + 1, .remaining = length - 1};
        read_ue(&r); // first_mb_in_slice
        unsigned type = read_ue(&r);
        unsigned pps = read_ue(&r);
        if (r.invalid || pps > 255 || type > 9 ||
            (unit->pps_id >= 0 && (unsigned)unit->pps_id != pps))
            return VA_STATUS_ERROR_INVALID_PARAMETER;
        unit->pps_id = pps;
        unit->idr |= nal_type == 5;
        type %= 5;
        if (type != 0 && type != 1 && type != 3) continue;
        read_bits(&r, 4 + p->seq_fields.bits.log2_max_frame_num_minus4);
        unsigned field = 0;
        if (!p->seq_fields.bits.frame_mbs_only_flag && (field = read_bits(&r, 1)))
            read_bits(&r, 1);
        if (nal_type == 5) read_ue(&r);
        if (p->seq_fields.bits.pic_order_cnt_type == 0) {
            read_bits(&r, 4 + p->seq_fields.bits.log2_max_pic_order_cnt_lsb_minus4);
            if (p->pic_fields.bits.pic_order_present_flag && !field) read_ue(&r);
        } else if (p->seq_fields.bits.pic_order_cnt_type == 1 &&
                   !p->seq_fields.bits.delta_pic_order_always_zero_flag) {
            read_ue(&r);
            if (p->pic_fields.bits.pic_order_present_flag && !field) read_ue(&r);
        }
        if (p->pic_fields.bits.redundant_pic_cnt_present_flag) read_ue(&r);
        if (type == 1) read_bits(&r, 1); // direct_spatial_mv_pred_flag
        unsigned override = read_bits(&r, 1);
        if (r.invalid) return VA_STATUS_ERROR_INVALID_PARAMETER;
        // Only slices without an override constrain the PPS defaults.
        if (!override &&
            (!note_default(&unit->default_l0, s->num_ref_idx_l0_active_minus1) ||
             (type == 1 && !note_default(&unit->default_l1, s->num_ref_idx_l1_active_minus1))))
            return VA_STATUS_ERROR_INVALID_PARAMETER;
    }
    return VA_STATUS_SUCCESS;
}

VAStatus asl_h264_prepend_parameters(struct asl_h264_access_unit *unit,
                                    const VAPictureParameterBufferH264 *picture,
                                    VAProfile profile, unsigned int width, unsigned int height) {
    if (unit->partial_slice || unit->pps_id < 0) return VA_STATUS_ERROR_INVALID_PARAMETER;
    uint8_t parameters[1024];
    size_t sps = unit->idr ? dmd_h264_build_sps_nalu(picture, profile, width, height,
                                                    parameters, sizeof(parameters)) : 0;
    if (unit->idr && !sps) return VA_STATUS_ERROR_ALLOCATION_FAILED;
    const VASliceParameterBufferH264 slice = {0};
    size_t pps = dmd_h264_build_pps_nalu_id(picture, NULL, 0, &slice, unit->pps_id,
        unit->default_l0 < 0 ? 0 : unit->default_l0,
        unit->default_l1 < 0 ? 0 : unit->default_l1, parameters + sps, sizeof(parameters) - sps);
    const size_t bytes = sps + pps;
    if (!pps || bytes > unit->capacity - unit->size) return VA_STATUS_ERROR_ALLOCATION_FAILED;
    memmove(unit->data + bytes, unit->data, unit->size);
    memcpy(unit->data, parameters, bytes);
    unit->size += bytes;
    return VA_STATUS_SUCCESS;
}
