#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <string.h>
#include <sys/ioctl.h>
#include <termios.h>

// Linux ARM64 TCGETS uses 19 control characters and encodes speeds in c_cflag.
// Ubuntu glibc 2.43 exposes numeric speeds in the public termios structure.
struct legacy_termios {
    tcflag_t iflag, oflag, cflag, lflag;
    cc_t line;
    cc_t cc[19];
};

static int denied(void)
{
    return errno == EACCES || errno == EPERM;
}

static int decode_speed(tcflag_t bits, speed_t *speed)
{
    static const speed_t low[] = {
        0, 50, 75, 110, 134, 150, 200, 300, 600, 1200, 1800, 2400, 4800, 9600, 19200, 38400
    };
    static const speed_t high[] = {
        0, 57600, 115200, 230400, 460800, 500000, 576000, 921600,
        1000000, 1152000, 1500000, 2000000, 2500000, 3000000, 3500000, 4000000
    };
    if (bits == CBAUDEX) return -1; // TCGETS cannot recover an arbitrary BOTHER rate.
    *speed = bits & CBAUDEX ? high[bits & 15] : low[bits & 15];
    return 0;
}

int isatty(int fd)
{
    int (*next)(int) = dlsym(RTLD_NEXT, "isatty");
    const int saved = errno;
    int result = next(fd);
    if (result || !denied()) return result;
    struct legacy_termios old;
    if (ioctl(fd, TCGETS, &old) < 0) return 0;
    errno = saved;
    return 1;
}

int tcgetattr(int fd, struct termios *value)
{
    int (*next)(int, struct termios *) = dlsym(RTLD_NEXT, "tcgetattr");
    const int saved = errno;
    int result = next(fd, value);
    if (result == 0 || !denied()) return result;
    const int original_error = errno;
    struct legacy_termios old;
    if (ioctl(fd, TCGETS, &old) < 0) return -1;
    speed_t output, input;
    tcflag_t input_bits = (old.cflag >> 16) & CBAUD;
    if (decode_speed(old.cflag & CBAUD, &output) ||
        (input_bits && decode_speed(input_bits, &input))) {
        errno = original_error;
        return -1;
    }
    if (!input_bits) input = output;
    *value = (struct termios) {
        .c_iflag = old.iflag, .c_oflag = old.oflag, .c_cflag = old.cflag,
        .c_lflag = old.lflag, .c_line = old.line, .c_ispeed = input, .c_ospeed = output,
    };
    memcpy(value->c_cc, old.cc, sizeof(old.cc));
    errno = saved;
    return 0;
}

int tcsetattr(int fd, int action, const struct termios *value)
{
    int (*next)(int, int, const struct termios *) = dlsym(RTLD_NEXT, "tcsetattr");
    const int saved = errno;
    int result = next(fd, action, value);
    if (result == 0 || !denied()) return result;
    unsigned long request;
    switch (action) {
        case TCSANOW: request = TCSETS; break;
        case TCSADRAIN: request = TCSETSW; break;
        case TCSAFLUSH: request = TCSETSF; break;
        default: return result;
    }
    speed_t output, input;
    tcflag_t input_bits = (value->c_cflag >> 16) & CBAUD;
    if (decode_speed(value->c_cflag & CBAUD, &output) ||
        (input_bits && decode_speed(input_bits, &input))) return result;
    if (!input_bits) input = output;
    if (output != value->c_ospeed || (value->c_ispeed && input != value->c_ispeed)) return result;

    struct legacy_termios old = {
        .iflag = value->c_iflag, .oflag = value->c_oflag,
        .cflag = value->c_cflag, .lflag = value->c_lflag, .line = value->c_line,
    };
    memcpy(old.cc, value->c_cc, sizeof(old.cc));
    result = ioctl(fd, request, &old);
    if (result == 0) errno = saved;
    return result;
}
#include <stdio.h>
#include <sys/stat.h>
#include <unistd.h>

int ttyname_r(int fd, char *name, size_t size)
{
    int (*next)(int, char *, size_t) = dlsym(RTLD_NEXT, "ttyname_r");
    int saved = errno;
    int result = next(fd, name, size);
    if (result != ENOTTY && result != EACCES && result != EPERM) return result;

    // libc's ttyname uses its internal isatty, which cannot be interposed.
    struct legacy_termios settings;
    char link[32], path[64];
    struct stat descriptor, target;
    snprintf(link, sizeof(link), "/proc/self/fd/%d", fd);
    ssize_t length = readlink(link, path, sizeof(path) - 1);
    if (length <= 9 || length >= (ssize_t)sizeof(path) - 1) return result;
    path[length] = '\0';
    if (strncmp(path, "/dev/pts/", 9) || path[9 + strspn(path + 9, "0123456789")] ||
        ioctl(fd, TCGETS, &settings) < 0 || fstat(fd, &descriptor) < 0 ||
        stat(path, &target) < 0 || descriptor.st_dev != target.st_dev ||
        descriptor.st_ino != target.st_ino) {
        errno = saved;
        return result;
    }
    errno = saved;
    if ((size_t)length >= size) return ERANGE;
    memcpy(name, path, (size_t)length + 1);
    return 0;
}

char *ttyname(int fd)
{
    static _Thread_local char path[4096];
    int result = ttyname_r(fd, path, sizeof(path));
    if (!result) return path;
    errno = result;
    return NULL;
}
