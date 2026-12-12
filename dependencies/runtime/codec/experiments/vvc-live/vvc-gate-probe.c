#include <fcntl.h>
#include <stdio.h>
#include <unistd.h>
#include <va/va.h>
#include <va/va_drm.h>

int main(void) {
    int fd = open("/dev/mali0", O_RDWR);
    if (fd < 0) return 1;
    VADisplay display = vaGetDisplayDRM(fd);
    int major, minor;
    if (!display || vaInitialize(display, &major, &minor)) return 2;
    VAProfile profiles[128];
    int count = 0;
    if (vaQueryConfigProfiles(display, profiles, &count)) return 3;
    int found = 0;
    for (int i = 0; i < count; i++)
        found |= profiles[i] == VAProfileVVCMain10;
    VAConfigAttrib attr = { VAConfigAttribRTFormat, VA_RT_FORMAT_YUV420_10 };
    VAConfigID config;
    VAStatus status = vaCreateConfig(display, VAProfileVVCMain10, VAEntrypointVLD,
                                     &attr, 1, &config);
    printf("VVC Main10 listed=%d config=%d\n", found, status);
    if (status == VA_STATUS_SUCCESS) vaDestroyConfig(display, config);
    vaTerminate(display);
    close(fd);
    return found ? status != VA_STATUS_SUCCESS : status != VA_STATUS_ERROR_UNSUPPORTED_PROFILE;
}