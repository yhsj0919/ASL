/* SPDX-License-Identifier: MIT */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/ioctl.h>
#include <linux/videodev2.h>
#include <unistd.h>

static _Atomic unsigned char camera_fds[65536];
static struct { void *address; size_t length; } mappings[128];
static pthread_mutex_t maps_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_once_t init_once = PTHREAD_ONCE_INIT;
static int (*pw_open)(const char *, int, ...), (*pw_close)(int), (*pw_dup)(int);
static int (*pw_ioctl)(int, unsigned long, ...), (*pw_unmap)(void *, size_t);
static void *(*pw_map)(void *, size_t, int, int, int, off64_t);

static void load_bridge(void) {
    void *handle = dlopen(getenv("ASL_CAMERA_V4L2_LIBRARY"), RTLD_NOW | RTLD_LOCAL);
    if (!handle) return;
    pw_open = dlsym(handle, "open");
    pw_close = dlsym(handle, "close");
    pw_dup = dlsym(handle, "dup");
    pw_ioctl = dlsym(handle, "ioctl");
    pw_map = dlsym(handle, "mmap64");
    pw_unmap = dlsym(handle, "munmap");
}
static int tracked(int fd) { return fd >= 0 && fd < 65536 && camera_fds[fd]; }

static int open_camera(const char *path, int flags) {
    pthread_once(&init_once, load_bridge);
    if (!pw_open) { errno = ENOENT; return -1; }
    int fd = pw_open(path, flags);
    if (fd >= 65536) { pw_close(fd); errno = EMFILE; return -1; }
    if (fd >= 0) camera_fds[fd] = 1;
    return fd;
}

#define OPEN_WRAPPER(name) \
int name(const char *path, int flags, ...) { \
    int (*next)(const char *, int, ...) = dlsym(RTLD_NEXT, #name); \
    if (!strcmp(path, "/dev/video0") && getenv("ASL_CAMERA_V4L2_LIBRARY")) return open_camera(path, flags); \
    if (!(flags & O_CREAT) && (flags & O_TMPFILE) != O_TMPFILE) return next(path, flags); \
    va_list ap; va_start(ap, flags); int mode = va_arg(ap, int); va_end(ap); \
    return next(path, flags, mode); \
}
OPEN_WRAPPER(open)
OPEN_WRAPPER(open64)

int ioctl(int fd, unsigned long request, ...) {
    int (*next)(int, unsigned long, ...) = dlsym(RTLD_NEXT, "ioctl");
    va_list ap; va_start(ap, request); void *arg = va_arg(ap, void *); va_end(ap);
    if (!tracked(fd)) return next(fd, request, arg);
    int result = pw_ioctl(fd, request, arg);
    if (result < 0 && errno == ENOTTY && request == VIDIOC_ENUM_FRAMEINTERVALS && arg) {
        struct v4l2_frmivalenum *interval = arg;
        if (interval->index == 0 && interval->pixel_format == V4L2_PIX_FMT_YUYV &&
                interval->width == 640 && interval->height == 480) {
            interval->type = V4L2_FRMIVAL_TYPE_DISCRETE;
            interval->discrete = (struct v4l2_fract){1, 10};
            result = 0;
        } else errno = EINVAL;
    }
    return result;
}

int close(int fd) {
    int (*next)(int) = dlsym(RTLD_NEXT, "close");
    if (!tracked(fd)) return next(fd);
    camera_fds[fd] = 0;
    return pw_close(fd);
}

int dup(int fd) {
    int (*next)(int) = dlsym(RTLD_NEXT, "dup");
    if (!tracked(fd)) return next(fd);
    int result = pw_dup(fd);
    if (result >= 65536) { pw_close(result); errno = EMFILE; return -1; }
    if (result >= 0) camera_fds[result] = 1;
    return result;
}

#define MMAP_WRAPPER(name, offset_type) \
void *name(void *addr, size_t len, int prot, int flags, int fd, offset_type offset) { \
    void *(*next)(void *, size_t, int, int, int, offset_type) = dlsym(RTLD_NEXT, #name); \
    if (!tracked(fd)) return next(addr, len, prot, flags, fd, offset); \
    void *result = pw_map(addr, len, prot, flags, fd, offset); \
    if (result == MAP_FAILED) return result; \
    pthread_mutex_lock(&maps_lock); \
    for (size_t i = 0; i < 128; i++) { \
        if (mappings[i].length) continue; \
        mappings[i].address = result; mappings[i].length = len; \
        pthread_mutex_unlock(&maps_lock); \
        return result; \
    } \
    pthread_mutex_unlock(&maps_lock); \
    pw_unmap(result, len); errno = ENOMEM; return MAP_FAILED; \
}
MMAP_WRAPPER(mmap, off_t)
MMAP_WRAPPER(mmap64, off64_t)

int munmap(void *addr, size_t len) {
    int (*next)(void *, size_t) = dlsym(RTLD_NEXT, "munmap");
    pthread_mutex_lock(&maps_lock);
    for (size_t i = 0; i < 128; i++) {
        if (!mappings[i].length || mappings[i].address != addr || mappings[i].length != len) continue;
        mappings[i].length = 0;
        pthread_mutex_unlock(&maps_lock);
        return pw_unmap(addr, len);
    }
    pthread_mutex_unlock(&maps_lock);
    return next(addr, len);
}
