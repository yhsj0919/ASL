#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <stddef.h>
#include <stdlib.h>
#include <string.h>
#include <sys/utsname.h>
#include <unistd.h>

int gethostname(char *name, size_t length)
{
    const char *model = getenv("ASL_GUEST_HOSTNAME");
    if (!model || !*model) {
        int (*real_gethostname)(char *, size_t) = dlsym(RTLD_NEXT, "gethostname");
        return real_gethostname(name, length);
    }
    size_t size = strlen(model) + 1;
    if (size > length) {
        if (length) memcpy(name, model, length);
        errno = ENAMETOOLONG;
        return -1;
    }
    memcpy(name, model, size);
    return 0;
}

int uname(struct utsname *value)
{
    int (*real_uname)(struct utsname *) = dlsym(RTLD_NEXT, "uname");
    int result = real_uname(value);
    const char *model = getenv("ASL_GUEST_HOSTNAME");
    if (result == 0 && model && *model && strlen(model) < sizeof(value->nodename))
        memcpy(value->nodename, model, strlen(model) + 1);
    return result;
}
