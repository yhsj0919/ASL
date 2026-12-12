/* SPDX-License-Identifier: Apache-2.0 */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <stdarg.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/ioctl.h>
#include <drm.h>

static void version_field(char *out,size_t *length,const char *value) {
    size_t bytes=strlen(value);
    if (out && *length) memcpy(out,value,*length<bytes ? *length : bytes);
    *length=bytes;
}

int ioctl(int fd,unsigned long request,...) {
    va_list arguments;
    va_start(arguments,request);
    void *argument=va_arg(arguments,void *);
    va_end(arguments);

    if (request==DRM_IOCTL_VERSION && argument) {
        struct stat opened, carrier;
        if (!fstat(fd,&opened) && !stat("/dev/mali0",&carrier) &&
            S_ISCHR(opened.st_mode) && opened.st_rdev==carrier.st_rdev) {
            struct drm_version *version=argument;
            version->version_major=1;
            version->version_minor=0;
            version->version_patchlevel=0;
            version_field(version->name,&version->name_len,"asl-va-carrier");
            version_field(version->date,&version->date_len,"");
            version_field(version->desc,&version->desc_len,"ASL virtual VA display");
            return 0;
        }
    }
    int (*forward)(int,unsigned long,...)=dlsym(RTLD_NEXT,"ioctl");
    if (!forward) { errno=ENOSYS; return -1; }
    return forward(fd,request,argument);
}
