#ifndef ASL_VA_EXPORT_H
#define ASL_VA_EXPORT_H

#include <va/va.h>
#include <va/va_drmcommon.h>
#include "decode_client.h"

// On success the caller owns the descriptor's FD. Keep the capture slot
// reserved until the importer has finished reading it.
VAStatus asl_va_export_surface_format(const struct asl_nv12_surface *, uint32_t, uint32_t, uint32_t, VADRMPRIMESurfaceDescriptor *);
VAStatus asl_va_export_surface(const struct asl_nv12_surface *surface, uint32_t mem_type,
                               uint32_t flags, VADRMPRIMESurfaceDescriptor *desc);
VAStatus asl_va_export_nv12(asl_decoder *decoder, uint32_t slot, uint32_t mem_type,
                            uint32_t flags, VADRMPRIMESurfaceDescriptor *desc);

#endif
