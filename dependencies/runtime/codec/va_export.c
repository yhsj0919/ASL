#include "va_export.h"
#include <drm_fourcc.h>
#include <fcntl.h>
#include <unistd.h>

VAStatus asl_va_export_surface_format(const struct asl_nv12_surface *allocation, uint32_t fourcc, uint32_t mem_type,
                            uint32_t flags, VADRMPRIMESurfaceDescriptor *desc) {
    if (!desc) return VA_STATUS_ERROR_INVALID_PARAMETER;
    if (mem_type != VA_SURFACE_ATTRIB_MEM_TYPE_DRM_PRIME_2)
        return VA_STATUS_ERROR_UNSUPPORTED_MEMORY_TYPE;

    const uint32_t layout = flags & (VA_EXPORT_SURFACE_COMPOSED_LAYERS | VA_EXPORT_SURFACE_SEPARATE_LAYERS);
    if (layout == (VA_EXPORT_SURFACE_COMPOSED_LAYERS | VA_EXPORT_SURFACE_SEPARATE_LAYERS) ||
        (flags & VA_EXPORT_SURFACE_WRITE_ONLY))
        return VA_STATUS_ERROR_INVALID_PARAMETER;

    struct asl_nv12_surface surface = *allocation;
    surface.fd = fcntl(allocation->fd, F_DUPFD_CLOEXEC, 0);
    if (surface.fd < 0)
        return VA_STATUS_ERROR_OPERATION_FAILED;

    *desc = (VADRMPRIMESurfaceDescriptor){
        .fourcc = fourcc,
        .width = surface.width,
        .height = surface.height,
        .num_objects = 1,
        .objects = {{
            .fd = surface.fd,
            .size = surface.size,
            .drm_format_modifier = DRM_FORMAT_MOD_LINEAR,
        }},
    };
    /* Unspecified layout uses separately importable Y and UV layers. */
    if (layout != VA_EXPORT_SURFACE_COMPOSED_LAYERS) {
        desc->num_layers = 2;
        desc->layers[0].drm_format = fourcc == VA_FOURCC_P010 ? DRM_FORMAT_R16 : DRM_FORMAT_R8;
        desc->layers[0].num_planes = 1;
        desc->layers[0].pitch[0] = surface.stride;
        desc->layers[1].drm_format = fourcc == VA_FOURCC_P010 ? DRM_FORMAT_GR1616 : DRM_FORMAT_GR88;
        desc->layers[1].num_planes = 1;
        desc->layers[1].offset[0] = surface.uv_offset;
        desc->layers[1].pitch[0] = surface.stride;
    } else {
        desc->num_layers = 1;
        desc->layers[0].drm_format = fourcc == VA_FOURCC_P010 ? DRM_FORMAT_P010 : DRM_FORMAT_NV12;
        desc->layers[0].num_planes = 2;
        desc->layers[0].offset[1] = surface.uv_offset;
        desc->layers[0].pitch[0] = surface.stride;
        desc->layers[0].pitch[1] = surface.stride;
    }
    return VA_STATUS_SUCCESS;
}

VAStatus asl_va_export_surface(const struct asl_nv12_surface *surface, uint32_t type, uint32_t flags, VADRMPRIMESurfaceDescriptor *desc) {
    return asl_va_export_surface_format(surface,VA_FOURCC_NV12,type,flags,desc);
}

VAStatus asl_va_export_nv12(asl_decoder *decoder, uint32_t slot, uint32_t mem_type,
                           uint32_t flags, VADRMPRIMESurfaceDescriptor *desc) {
    struct asl_nv12_surface surface;
    if (asl_decoder_surface(decoder,slot,&surface)<0) return VA_STATUS_ERROR_OPERATION_FAILED;
    VAStatus status=asl_va_export_surface(&surface,mem_type,flags,desc);
    close(surface.fd);
    return status;
}
