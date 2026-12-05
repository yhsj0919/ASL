/* SPDX-License-Identifier: Apache-2.0. Adapted from DroidSpaces Media Decode 4524be7. */
static VAStatus unsupported_SetImagePalette(VADriverContextP ctx, VAImageID image, unsigned char *palette)
{
    (void)ctx;
    (void)image;
    (void)palette;
    return VA_STATUS_ERROR_UNIMPLEMENTED;
}

static VAStatus unsupported_PutImage(VADriverContextP ctx, VASurfaceID surface, VAImageID image, int src_x, int src_y, unsigned int src_width, unsigned int src_height, int dest_x, int dest_y, unsigned int dest_width, unsigned int dest_height)
{
    (void)ctx;
    (void)surface;
    (void)image;
    (void)src_x;
    (void)src_y;
    (void)src_width;
    (void)src_height;
    (void)dest_x;
    (void)dest_y;
    (void)dest_width;
    (void)dest_height;
    return VA_STATUS_ERROR_UNIMPLEMENTED;
}

static VAStatus unsupported_CreateSubpicture(VADriverContextP ctx, VAImageID image, VASubpictureID *subpicture)
{
    (void)ctx;
    (void)image;
    (void)subpicture;
    return VA_STATUS_ERROR_UNIMPLEMENTED;
}

static VAStatus unsupported_DestroySubpicture(VADriverContextP ctx, VASubpictureID subpicture)
{
    (void)ctx;
    (void)subpicture;
    return VA_STATUS_ERROR_UNIMPLEMENTED;
}

static VAStatus unsupported_SetSubpictureImage(VADriverContextP ctx, VASubpictureID subpicture, VAImageID image)
{
    (void)ctx;
    (void)subpicture;
    (void)image;
    return VA_STATUS_ERROR_UNIMPLEMENTED;
}

static VAStatus unsupported_SetSubpictureChromakey(VADriverContextP ctx, VASubpictureID subpicture, unsigned int chromakey_min, unsigned int chromakey_max, unsigned int chromakey_mask)
{
    (void)ctx;
    (void)subpicture;
    (void)chromakey_min;
    (void)chromakey_max;
    (void)chromakey_mask;
    return VA_STATUS_ERROR_UNIMPLEMENTED;
}

static VAStatus unsupported_SetSubpictureGlobalAlpha(VADriverContextP ctx, VASubpictureID subpicture, float global_alpha)
{
    (void)ctx;
    (void)subpicture;
    (void)global_alpha;
    return VA_STATUS_ERROR_UNIMPLEMENTED;
}

static VAStatus unsupported_AssociateSubpicture(VADriverContextP ctx, VASubpictureID subpicture, VASurfaceID *target_surfaces, int num_surfaces, short src_x, short src_y, unsigned short src_width, unsigned short src_height, short dest_x, short dest_y, unsigned short dest_width, unsigned short dest_height, unsigned int flags)
{
    (void)ctx;
    (void)subpicture;
    (void)target_surfaces;
    (void)num_surfaces;
    (void)src_x;
    (void)src_y;
    (void)src_width;
    (void)src_height;
    (void)dest_x;
    (void)dest_y;
    (void)dest_width;
    (void)dest_height;
    (void)flags;
    return VA_STATUS_ERROR_UNIMPLEMENTED;
}

static VAStatus unsupported_DeassociateSubpicture(VADriverContextP ctx, VASubpictureID subpicture, VASurfaceID *target_surfaces, int num_surfaces)
{
    (void)ctx;
    (void)subpicture;
    (void)target_surfaces;
    (void)num_surfaces;
    return VA_STATUS_ERROR_UNIMPLEMENTED;
}

#define UNSUPPORTED(name, ...) \
    static VAStatus name(VADriverContextP, __VA_ARGS__) { return VA_STATUS_ERROR_UNIMPLEMENTED; }
UNSUPPORTED(display_get_set, VADisplayAttribute *, int)
#undef UNSUPPORTED

static VAStatus subpicture_formats(VADriverContextP, VAImageFormat *, unsigned *, unsigned *count) {
    *count=0;
    return VA_STATUS_SUCCESS;
}
static VAStatus display_attributes(VADriverContextP, VADisplayAttribute *, int *count) {
    *count=0;
    return VA_STATUS_SUCCESS;
}