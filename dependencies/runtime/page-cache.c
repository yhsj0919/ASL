// Android host only. Advise clean pages without following links or changing files.
#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <sys/stat.h>
#include <unistd.h>

JNIEXPORT jint JNICALL Java_dev_asl_runtime_SessionPageCache_discard(
        JNIEnv *env, jobject self, jbyteArray bytes) {
    (void)self;
    jsize n = (*env)->GetArrayLength(env, bytes);
    if (n <= 0 || n >= PATH_MAX) return EINVAL;
    char path[PATH_MAX];
    (*env)->GetByteArrayRegion(env, bytes, 0, n, (jbyte *)path);
    path[n] = 0;
    int fd = open(path, O_RDONLY | O_CLOEXEC | O_NONBLOCK | O_NOFOLLOW);
    if (fd < 0) return errno;
    struct stat st;
    int result = EINVAL;
    if (!fstat(fd, &st) && S_ISREG(st.st_mode) && st.st_size >= 8388608)
        result = posix_fadvise(fd, 0, 0, POSIX_FADV_DONTNEED);
    close(fd);
    return result;
}
