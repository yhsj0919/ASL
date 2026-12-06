#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <signal.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/file.h>
#include <sys/ipc.h>
#include <sys/sem.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#define MAX_SEMS 64
#define MAX_UNDO 64
struct undo { pid_t pid; int adjustment[MAX_SEMS]; };
struct state {
    int id, count;
    key_t key;
    time_t changed, operated;
    int value[MAX_SEMS];
    pid_t last_pid[MAX_SEMS];
    struct undo undo[MAX_UNDO];
};

key_t ftok(const char *path, int id)
{
    struct stat st;
    if (stat(path, &st) < 0) return (key_t)-1;
    return (key_t)(((unsigned)id & 255) << 24 |
                   ((unsigned)st.st_dev & 255) << 16 |
                   ((unsigned)st.st_ino & 65535));
}

/* One lock protects key lookup, allocation and atomic updates across guest processes. */
static int lock_namespace(void)
{
    if (mkdir("/tmp/.asl-sysv-sem", 0700) < 0 && errno != EEXIST) return -1;
    int fd = open("/tmp/.asl-sysv-sem/lock", O_CREAT | O_RDWR | O_CLOEXEC | O_NOFOLLOW, 0600);
    if (fd >= 0 && flock(fd, LOCK_EX) < 0) {
        int error = errno;
        close(fd);
        errno = error;
        return -1;
    }
    return fd;
}

static int finish(int lock, int answer)
{
    int error = errno;
    close(lock);
    errno = error;
    return answer;
}

static int fail(int lock, int error)
{
    errno = error;
    return finish(lock, -1);
}

static int file_for(int id, int flags)
{
    char path[64];
    snprintf(path, sizeof(path), "/tmp/.asl-sysv-sem/set-%d", id);
    return open(path, flags | O_CLOEXEC | O_NOFOLLOW, 0600);
}

static int load(int id, struct state *s)
{
    int fd = file_for(id, O_RDONLY);
    if (fd < 0) return -1;
    ssize_t n = read(fd, s, sizeof(*s));
    close(fd);
    if (n == sizeof(*s) && s->id == id && s->count > 0 && s->count <= MAX_SEMS) return 0;
    errno = EIO;
    return -1;
}

/* Take a snapshot and rename it so a terminated client cannot leave a partial update. */
static int save(const struct state *s)
{
    char path[64];
    char staging[] = "/tmp/.asl-sysv-sem/tmp-XXXXXX";
    snprintf(path, sizeof(path), "/tmp/.asl-sysv-sem/set-%d", s->id);
    int fd = mkstemp(staging);
    if (fd < 0) return -1;
    ssize_t n = write(fd, s, sizeof(*s));
    int error = n < 0 ? errno : EIO;
    close(fd);
    if (n == sizeof(*s) && rename(staging, path) == 0) return 0;
    if (n == sizeof(*s)) error = errno;
    unlink(staging);
    errno = error;
    return -1;
}

int semget(key_t key, int count, int flags)
{
    if (count < 0 || count > MAX_SEMS) { errno = EINVAL; return -1; }
    int lock = lock_namespace();
    if (lock < 0) return -1;
    struct state s;
    int id, available = 0;
    if (key != IPC_PRIVATE) {
        char link[64];
        snprintf(link, sizeof(link), "/tmp/.asl-sysv-sem/key-%08x", (unsigned)key);
        int fd = open(link, O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
        if (fd >= 0) {
            ssize_t n = read(fd, &id, sizeof(id));
            close(fd);
            if (n == sizeof(id) && load(id, &s) == 0 && s.key == key) {
                if ((flags & (IPC_CREAT | IPC_EXCL)) == (IPC_CREAT | IPC_EXCL)) return fail(lock, EEXIST);
                if (count > s.count) return fail(lock, EINVAL);
                return finish(lock, id);
            }
        }
        if (!(flags & IPC_CREAT)) return fail(lock, ENOENT);
    }
    if (!count) return fail(lock, EINVAL);
    for (int attempt = 0; attempt < 64; attempt++) {
        id = (int)(arc4random() & INT_MAX);
        if (!id) continue;
        if (load(id, &s) < 0 && errno == ENOENT) { available = 1; break; }
    }
    if (!available) return fail(lock, ENOSPC);
    s = (struct state){ .id = id, .count = count, .key = key, .changed = time(NULL) };
    if (save(&s) < 0) return finish(lock, -1);
    if (key != IPC_PRIVATE) {
        char link[64];
        snprintf(link, sizeof(link), "/tmp/.asl-sysv-sem/key-%08x", (unsigned)key);
        int fd = open(link, O_CREAT | O_TRUNC | O_WRONLY | O_CLOEXEC | O_NOFOLLOW, 0600);
        if (fd < 0) return finish(lock, -1);
        ssize_t n = write(fd, &id, sizeof(id));
        close(fd);
        if (n != sizeof(id)) return fail(lock, EIO);
    }
    return finish(lock, id);
}

static int reap(struct state *s)
{
    int changed = 0;
    for (int i = 0; i < MAX_UNDO; i++) {
        struct undo *u = &s->undo[i];
        if (!u->pid || kill(u->pid, 0) == 0 || errno != ESRCH) continue;
        for (int j = 0; j < s->count; j++) {
            int value = s->value[j] + u->adjustment[j];
            s->value[j] = value < 0 ? 0 : value > 32767 ? 32767 : value;
        }
        *u = (struct undo){0};
        changed = 1;
    }
    return changed;
}

int semctl(int id, int number, int command, ...)
{
    int lock = lock_namespace();
    if (lock < 0) return -1;
    struct state s;
    if (load(id, &s) < 0) return fail(lock, errno == ENOENT ? EINVAL : errno);
    if (reap(&s) && save(&s) < 0) return finish(lock, -1);
    switch (command) {
    case IPC_RMID: {
        char path[64];
        snprintf(path, sizeof(path), "/tmp/.asl-sysv-sem/set-%d", id);
        return finish(lock, unlink(path));
    }
    case GETVAL:
    case GETPID:
    case SETVAL:
        if (number < 0 || number >= s.count) return fail(lock, EINVAL);
        break;
    default:
        return fail(lock, ENOSYS);
    }
    if (command == GETVAL) return finish(lock, s.value[number]);
    if (command == GETPID) return finish(lock, s.last_pid[number]);
    va_list args;
    va_start(args, command);
    int value = va_arg(args, int);
    va_end(args);
    if (value < 0 || value > 32767) return fail(lock, ERANGE);
    s.value[number] = value;
    s.last_pid[number] = getpid();
    s.changed = time(NULL);
    for (int i = 0; i < MAX_UNDO; i++) s.undo[i].adjustment[number] = 0;
    return finish(lock, save(&s));
}

static int apply_ops(struct state *s, const struct sembuf *ops, size_t count)
{
    struct undo *owner = NULL;
    pid_t pid = getpid();
    for (size_t i = 0; i < count; i++) {
        unsigned number = ops[i].sem_num;
        if (number >= (unsigned)s->count) return -EFBIG;
        int delta = ops[i].sem_op;
        int value = s->value[number] + delta;
        if ((!delta && value) || value < 0) return (ops[i].sem_flg & IPC_NOWAIT) ? -EAGAIN : 1;
        if (value > 32767) return -ERANGE;
        if (delta && (ops[i].sem_flg & SEM_UNDO)) {
            if (!owner) {
                for (int j = 0; j < MAX_UNDO; j++) {
                    if (s->undo[j].pid == pid) { owner = &s->undo[j]; break; }
                    if (!s->undo[j].pid && !owner) owner = &s->undo[j];
                }
                if (!owner) return -ENOSPC;
                owner->pid = pid;
            }
            int adjustment = owner->adjustment[number] - delta;
            if (adjustment < -32767 || adjustment > 32767) return -ERANGE;
            owner->adjustment[number] = adjustment;
        }
        s->value[number] = value;
        s->last_pid[number] = pid;
    }
    s->operated = time(NULL);
    return 0;
}

int semop(int id, struct sembuf *ops, size_t count)
{
    if (!count || count > 500) { errno = count ? E2BIG : EINVAL; return -1; }
    int waited = 0;
    for (;;) {
        int lock = lock_namespace();
        if (lock < 0) return -1;
        struct state s;
        if (load(id, &s) < 0) return fail(lock, errno == ENOENT ? (waited ? EIDRM : EINVAL) : errno);
        if (reap(&s) && save(&s) < 0) return finish(lock, -1);
        int status = apply_ops(&s, ops, count);
        if (status == 0) return finish(lock, save(&s));
        if (status < 0) return fail(lock, -status);
        finish(lock, 0);
        waited = 1;
        if (nanosleep(&(struct timespec){ .tv_nsec = 10000000 }, NULL) < 0) return -1;
    }
}
