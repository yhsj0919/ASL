#define _GNU_SOURCE
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <dlfcn.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <time.h>
#include <sys/stat.h>

static long long ns(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long long)ts.tv_sec * 1000000000 + ts.tv_nsec;
}
static _Atomic unsigned next_swap;
static __eglMustCastToProperFunctionPointerType lookup(const char *name) {
    __typeof__(&eglGetProcAddress) next = dlsym(RTLD_NEXT, "eglGetProcAddress");
    return next ? next(name) : NULL;
}
EGLBoolean EGLAPIENTRY eglSwapBuffers(EGLDisplay display, EGLSurface surface) {
    PFNEGLSWAPBUFFERSPROC next = dlsym(RTLD_NEXT, "eglSwapBuffers");
    if (!next) return EGL_FALSE;
    unsigned id = atomic_fetch_add(&next_swap, 1);
    long long start = ns();
    fprintf(stderr, "ASLQA swap-in id=%u ns=%lld\n", id, start);
    EGLBoolean result = next(display, surface);
    fprintf(stderr, "ASLQA swap-out id=%u ns=%lld ok=%u\n", id, ns(), result);
    return result;
}
static EGLImageKHR EGLAPIENTRY image(EGLDisplay display, EGLContext context, EGLenum target,
                                     EGLClientBuffer buffer, const EGLint *attrs) {
    PFNEGLCREATEIMAGEKHRPROC next = (PFNEGLCREATEIMAGEKHRPROC)lookup("eglCreateImageKHR");
    if (!next) return EGL_NO_IMAGE_KHR;
    int fd = -1;
    unsigned format = 0;
    int width = 0, height = 0, stride = 0, offset = 0;
    uint64_t modifier = 0;
    unsigned modifier_parts = 0;
    if (target == EGL_LINUX_DMA_BUF_EXT && attrs) {
        for (const EGLint *a = attrs; *a != EGL_NONE; a += 2) {
            if (a[0] == EGL_DMA_BUF_PLANE0_FD_EXT) fd = a[1];
            if (a[0] == EGL_LINUX_DRM_FOURCC_EXT) format = a[1];
            if (a[0] == EGL_WIDTH) width = a[1];
            if (a[0] == EGL_HEIGHT) height = a[1];
            if (a[0] == EGL_DMA_BUF_PLANE0_PITCH_EXT) stride = a[1];
            if (a[0] == EGL_DMA_BUF_PLANE0_OFFSET_EXT) offset = a[1];
            if (a[0] == EGL_DMA_BUF_PLANE0_MODIFIER_LO_EXT) {
                modifier |= (uint32_t)a[1];
                modifier_parts |= 1;
            }
            if (a[0] == EGL_DMA_BUF_PLANE0_MODIFIER_HI_EXT) {
                modifier |= (uint64_t)(uint32_t)a[1] << 32;
                modifier_parts |= 2;
            }
        }
    }
    long long start = ns();
    EGLImageKHR result = next(display, context, target, buffer, attrs);
    struct stat st;
    if (fd >= 0 && fstat(fd, &st) == 0)
        fprintf(stderr, "ASLQA import start=%lld end=%lld fd=%d inode=%llu bytes=%lld "
                "format=%08x size=%dx%d stride=%d offset=%d modifier=%016llx modifier_parts=%u ok=%d\n",
                start, ns(), fd, (unsigned long long)st.st_ino, (long long)st.st_size,
                format, width, height, stride, offset, (unsigned long long)modifier,
                modifier_parts, result != EGL_NO_IMAGE_KHR);
    return result;
}
EGLAPI __eglMustCastToProperFunctionPointerType EGLAPIENTRY eglGetProcAddress(const char *name) {
    if (strcmp(name, "eglCreateImageKHR") == 0) return (__eglMustCastToProperFunctionPointerType)image;
    if (strcmp(name, "eglSwapBuffers") == 0) return (__eglMustCastToProperFunctionPointerType)eglSwapBuffers;
    return lookup(name);
}
