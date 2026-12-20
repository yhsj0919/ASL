// libddexec.so: starts an ELF program from the app's data directory.
//
// usage: libddexec.so <file> <argv0> [args...]
//
// From targetSdk 29, Android refuses execve() of app data files, but still lets the app map them
// executable, and executes the APK's extracted libraries. This executable is one of those libraries:
// it maps <file> (and its PT_INTERP, if it names one) the way the kernel's ELF loader would, builds the
// stack the kernel would have built for "<argv0> [args...]", and jumps to the entry point.
// It is freestanding: no libc, no relocations, so the kernel can run it as a static PIE.

#include <elf.h>
#include <stddef.h>
#include <stdint.h>

#define SYS_getcwd 17
#define SYS_faccessat 48
#define SYS_openat 56
#define SYS_close 57
#define SYS_pread64 67
#define SYS_write 64
#define SYS_exit_group 94
#define SYS_munmap 215
#define SYS_execve 221
#define SYS_mmap 222
#define SYS_mprotect 226
#define SYS_getpid 172

#define AT_FDCWD_ (-100)
#define O_RDONLY_ 0
#define O_CLOEXEC_ 02000000
#define PROT_READ_ 1
#define PROT_WRITE_ 2
#define PROT_EXEC_ 4
#define MAP_PRIVATE_ 0x02
#define MAP_FIXED_ 0x10
#define MAP_ANONYMOUS_ 0x20
#define MAX_PHDRS 64
#define STACK_GAP 65536

static long sys6(long n, long a, long b, long c, long d, long e, long f) {
    register long x8 __asm__("x8") = n;
    register long x0 __asm__("x0") = a;
    register long x1 __asm__("x1") = b;
    register long x2 __asm__("x2") = c;
    register long x3 __asm__("x3") = d;
    register long x4 __asm__("x4") = e;
    register long x5 __asm__("x5") = f;
    __asm__ volatile("svc #0" : "+r"(x0) : "r"(x8), "r"(x1), "r"(x2), "r"(x3), "r"(x4), "r"(x5) : "memory", "cc");
    return x0;
}

static size_t slen(const char *s) {
    size_t n = 0;
    while (s[n]) n++;
    return n;
}

static int seq(const char *a, const char *b) {
    while (*a && *a == *b) a++, b++;
    return *a == *b;
}

static const char *env_get(char **envp, const char *name) {
    size_t n = slen(name);
    for (; *envp; envp++) {
        size_t i = 0;
        while (i < n && (*envp)[i] == name[i]) i++;
        if (i == n && (*envp)[n] == '=') return *envp + n + 1;
    }
    return 0;
}

static void out(const char *s) { sys6(SYS_write, 2, (long)s, (long)slen(s), 0, 0, 0); }

static void out_num(long v) {
    char buf[24];
    int i = (int)sizeof(buf) - 1;
    buf[i] = 0;
    unsigned long u = v < 0 ? (unsigned long)-v : (unsigned long)v;
    do {
        buf[--i] = (char)('0' + u % 10);
        u /= 10;
    } while (u && i > 1);
    if (v < 0) buf[--i] = '-';
    out(buf + i);
}

__attribute__((noreturn)) static void die(const char *what, const char *path, long err) {
    out("libddexec: ");
    if (path) {
        out(path);
        out(": ");
    }
    out(what);
    if (err) {
        out(" (");
        out_num(err);
        out(")");
    }
    out("\n");
    sys6(SYS_exit_group, 127, 0, 0, 0, 0, 0);
    __builtin_unreachable();
}

static long xpread(int fd, void *buf, size_t len, long off) {
    size_t done = 0;
    while (done < len) {
        long n = sys6(SYS_pread64, fd, (long)((char *)buf + done), (long)(len - done), off + (long)done, 0, 0);
        if (n <= 0) return n < 0 ? n : -1;
        done += (size_t)n;
    }
    return (long)done;
}

struct image {
    uintptr_t base;
    uintptr_t phdr;
    uintptr_t entry;
    unsigned long phnum;
    unsigned long phent;
    char interp[256];
};

static uintptr_t trunc_page(uintptr_t v, uintptr_t page) { return v & ~(page - 1); }
static uintptr_t round_page(uintptr_t v, uintptr_t page) { return (v + page - 1) & ~(page - 1); }

static int prot_of(uint32_t flags) {
    return ((flags & PF_R) ? PROT_READ_ : 0) | ((flags & PF_W) ? PROT_WRITE_ : 0) | ((flags & PF_X) ? PROT_EXEC_ : 0);
}

static void map_failed(const char *path, long r) { die("cannot map a segment", path, r); }

static void read_interp(int fd, const Elf64_Phdr *ph, int phnum, char *interp, size_t size, const char *path) {
    interp[0] = 0;
    for (int i = 0; i < phnum; i++) {
        if (ph[i].p_type != PT_INTERP) continue;
        if (ph[i].p_filesz == 0 || ph[i].p_filesz >= size) die("bad PT_INTERP", path, 0);
        if (xpread(fd, interp, ph[i].p_filesz, (long)ph[i].p_offset) != (long)ph[i].p_filesz)
            die("truncated PT_INTERP", path, 0);
        interp[ph[i].p_filesz] = 0;
    }
}

static int read_headers(const char *path, Elf64_Ehdr *eh, Elf64_Phdr *ph) {
    int fd = (int)sys6(SYS_openat, AT_FDCWD_, (long)path, O_RDONLY_ | O_CLOEXEC_, 0, 0, 0);
    if (fd < 0) die("cannot open", path, fd);
    if (xpread(fd, eh, sizeof(*eh), 0) != (long)sizeof(*eh)) die("not an ELF file", path, 0);
    if (eh->e_ident[EI_MAG0] != ELFMAG0 || eh->e_ident[EI_MAG1] != ELFMAG1 || eh->e_ident[EI_MAG2] != ELFMAG2 ||
        eh->e_ident[EI_MAG3] != ELFMAG3 || eh->e_ident[EI_CLASS] != ELFCLASS64 || eh->e_machine != EM_AARCH64 ||
        (eh->e_type != ET_EXEC && eh->e_type != ET_DYN) || eh->e_phentsize != sizeof(Elf64_Phdr) ||
        eh->e_phnum == 0 || eh->e_phnum > MAX_PHDRS)
        die("not a 64-bit ARM ELF program", path, 0);
    long size = (long)eh->e_phnum * (long)sizeof(Elf64_Phdr);
    if (xpread(fd, ph, (size_t)size, (long)eh->e_phoff) != size) die("truncated program headers", path, 0);
    return fd;
}

static void interp_of(const char *path, char *interp, size_t size) {
    Elf64_Ehdr eh;
    Elf64_Phdr ph[MAX_PHDRS];
    int fd = read_headers(path, &eh, ph);
    read_interp(fd, ph, eh.e_phnum, interp, size, path);
    sys6(SYS_close, fd, 0, 0, 0, 0, 0);
}

static void load(const char *path, struct image *im, uintptr_t page) {
    Elf64_Ehdr eh;
    Elf64_Phdr ph[MAX_PHDRS];
    int fd = read_headers(path, &eh, ph);

    uintptr_t lo = UINTPTR_MAX, hi = 0;
    for (int i = 0; i < eh.e_phnum; i++) {
        if (ph[i].p_type != PT_LOAD) continue;
        uintptr_t s = trunc_page(ph[i].p_vaddr, page), e = round_page(ph[i].p_vaddr + ph[i].p_memsz, page);
        if (s < lo) lo = s;
        if (e > hi) hi = e;
    }
    if (lo >= hi) die("no loadable segments", path, 0);

    uintptr_t bias = 0;
    if (eh.e_type == ET_DYN) {
        long r = sys6(SYS_mmap, 0, (long)(hi - lo), 0, MAP_PRIVATE_ | MAP_ANONYMOUS_, -1, 0);
        if (r < 0 && r > -4096) map_failed(path, r);
        bias = (uintptr_t)r - lo;
    }

    for (int i = 0; i < eh.e_phnum; i++) {
        Elf64_Phdr *p = &ph[i];
        if (p->p_type != PT_LOAD || p->p_memsz == 0) continue;
        int prot = prot_of(p->p_flags);
        uintptr_t seg = bias + p->p_vaddr;
        uintptr_t start = trunc_page(seg, page);
        uintptr_t file_end = seg + p->p_filesz;
        uintptr_t mem_end = round_page(seg + p->p_memsz, page);
        int zero_tail = p->p_memsz > p->p_filesz && (file_end & (page - 1)) != 0;
        if (p->p_filesz > 0) {
            uintptr_t len = round_page(file_end, page) - start;
            long r = sys6(SYS_mmap, (long)start, (long)len, prot | (zero_tail ? PROT_WRITE_ : 0),
                          MAP_PRIVATE_ | MAP_FIXED_, fd, (long)trunc_page(p->p_offset, page));
            if (r < 0 && r > -4096) map_failed(path, r);
            if (zero_tail) {
                for (volatile char *z = (volatile char *)file_end; (uintptr_t)z < round_page(file_end, page); z++) *z = 0;
                if (!(prot & PROT_WRITE_)) sys6(SYS_mprotect, (long)trunc_page(file_end, page), (long)page, prot, 0, 0, 0);
            }
        }
        uintptr_t anon = p->p_filesz > 0 ? round_page(file_end, page) : start;
        if (mem_end > anon) {
            long r = sys6(SYS_mmap, (long)anon, (long)(mem_end - anon), prot, MAP_PRIVATE_ | MAP_FIXED_ | MAP_ANONYMOUS_, -1, 0);
            if (r < 0 && r > -4096) map_failed(path, r);
        }
    }

    im->base = bias;
    im->entry = bias + eh.e_entry;
    im->phnum = eh.e_phnum;
    im->phent = eh.e_phentsize;
    im->phdr = 0;
    read_interp(fd, ph, eh.e_phnum, im->interp, sizeof(im->interp), path);
    for (int i = 0; i < eh.e_phnum; i++)
        if (ph[i].p_type == PT_PHDR) im->phdr = bias + ph[i].p_vaddr;
    if (!im->phdr) {
        for (int i = 0; i < eh.e_phnum; i++) {
            Elf64_Phdr *p = &ph[i];
            if (p->p_type == PT_LOAD && eh.e_phoff >= p->p_offset && eh.e_phoff < p->p_offset + p->p_filesz) {
                im->phdr = bias + p->p_vaddr + (eh.e_phoff - p->p_offset);
                break;
            }
        }
    }
    if (!im->phdr) die("program headers are not in a loaded segment", path, 0);
    sys6(SYS_close, fd, 0, 0, 0, 0, 0);
}

static unsigned long auxv_get(const uintptr_t *auxv, unsigned long type, unsigned long fallback) {
    for (; auxv[0] != AT_NULL; auxv += 2)
        if (auxv[0] == type) return auxv[1];
    return fallback;
}

static int is_self_exe(const char *execfn) {
    if (!execfn) return 0;
    if (seq(execfn, "/proc/self/exe") || seq(execfn, "/proc/thread-self/exe")) return 1;
    const char *p = "/proc/";
    while (*p && *p == *execfn) p++, execfn++;
    if (*p) return 0;
    char num[24];
    int i = (int)sizeof(num) - 1;
    num[i] = 0;
    unsigned long pid = (unsigned long)sys6(SYS_getpid, 0, 0, 0, 0, 0, 0);
    do {
        num[--i] = (char)('0' + pid % 10);
        pid /= 10;
    } while (pid && i > 0);
    const char *d = num + i;
    while (*d && *d == *execfn) d++, execfn++;
    return !*d && seq(execfn, "/exe");
}

static const char *guest_interp(char **envp, const char *interp, char *buf, size_t size) {
    const char *root = env_get(envp, "DDNATV_ROOT");
    if (!root || interp[0] != '/') return interp;
    size_t a = slen(root), b = slen(interp);
    if (a + b + 1 > size) return interp;
    for (size_t i = 0; i < a; i++) buf[i] = root[i];
    for (size_t i = 0; i <= b; i++) buf[a + i] = interp[i];
    if (sys6(SYS_faccessat, AT_FDCWD_, (long)buf, 0, 0, 0, 0) != 0) return interp;
    return buf;
}

// Static ELF programs cannot load the hook that translates guest paths.
static void replace_static_directory(char **env, const char *setting, size_t key,
                                     const char *root, char *buffer, size_t size) {
    size_t prefix = slen(root), suffix = slen(setting + key);
    if (key + prefix + suffix + 1 > size) return;
    for (; *env; env++) {
        if (!seq(*env, setting)) continue;
        for (size_t i = 0; i < key; i++) buffer[i] = setting[i];
        for (size_t i = 0; i < prefix; i++) buffer[key + i] = root[i];
        for (size_t i = 0; i <= suffix; i++) buffer[key + prefix + i] = setting[key + i];
        *env = buffer;
        return;
    }
}

static const char *guest_path(const char *root, const char *path) {
    size_t n = 0;
    while (root[n] && root[n] == path[n]) n++;
    if (root[n]) return 0;
    if (!path[n]) return "/";
    return path[n] == '/' ? path + n : 0;
}

/* Android user 0 exposes one private directory under both data path prefixes. */
static const char *guest_root_path(const char *root, const char *path) {
    const char *mapped = guest_path(root, path);
    if (mapped) return mapped;
    const char old_prefix[] = "/data/data/";
    const char user_prefix[] = "/data/user/0/";
    size_t i = 0;
    while (user_prefix[i] && root[i] == user_prefix[i]) i++;
    size_t j = 0;
    while (old_prefix[j] && path[j] == old_prefix[j]) j++;
    if (!user_prefix[i] && !old_prefix[j]) return guest_path(root + i, path + j);
    i = j = 0;
    while (old_prefix[i] && root[i] == old_prefix[i]) i++;
    while (user_prefix[j] && path[j] == user_prefix[j]) j++;
    if (!old_prefix[i] && !user_prefix[j]) return guest_path(root + i, path + j);
    return 0;
}

// Copy a colon-separated certificate directory list, mapping only Guest-root entries.
static void copy_guest_ca_dirs(char *out, char *dirs, const char *root) {
    for (char *entry = dirs;;) {
        char *end = entry;
        while (*end && *end != ':') end++;
        int more = *end == ':';
        *end = 0;
        const char *mapped = guest_root_path(root, entry);
        const char *source = mapped ? mapped : entry;
        while (*source) *out++ = *source++;
        if (!more) break;
        *out++ = ':';
        entry = end + 1;
    }
    *out = 0;
}
static void dispatch_static(const char *path, char **args, long nargs, char **envp, long nenv) {
    const char *mapper = env_get(envp, "DDNATV_STATIC_MAPPER");
    const char *root = env_get(envp, "DDNATV_ROOT");
    if (!mapper || !root || !*root) return;
    const char *target = guest_root_path(root, path);
    if (!target) return;

    char cwd[4096];
    long status = sys6(SYS_getcwd, (long)cwd, sizeof(cwd), 0, 0, 0, 0);
    const char *workdir = status > 0 ? guest_root_path(root, cwd) : 0;
    if (!workdir) workdir = "/";

    const char *binds = env_get(envp, "DDNATV_BINDS");
    size_t bind_chars = binds ? slen(binds) : 0;
    size_t bind_count = 0;
    if (bind_chars) {
        bind_count = 1;
        for (size_t i = 0; i < bind_chars; i++) if (binds[i] == '|') bind_count++;
    }
    char **command = __builtin_alloca(((size_t)nargs + 7 + 2 * bind_count) * sizeof(char *));
    long count = 0;
    command[count++] = (char *)mapper;
    command[count++] = "-r";
    command[count++] = (char *)root;
    if (bind_chars) {
        char *binding = __builtin_alloca(bind_chars + 1);
        for (size_t i = 0; i <= bind_chars; i++) binding[i] = binds[i];
        char *entry = binding;
        for (size_t i = 0; i <= bind_chars; i++) {
            if (binding[i] != '|' && binding[i] != 0) continue;
            binding[i] = 0;
            if (*entry) {
                command[count++] = "-b";
                command[count++] = entry;
            }
            entry = binding + i + 1;
        }
    }
    command[count++] = "-w";
    command[count++] = (char *)workdir;
    command[count++] = (char *)target;
    for (long i = 1; i < nargs; i++) command[count++] = args[i];
    command[count] = 0;

    /* Guest glibc preloads must stay out of the host bionic mapper. */
    char **environment = __builtin_alloca((size_t)(nenv + 3) * sizeof(char *));
    count = 0;
    const char *preload = env_get(envp, "LD_PRELOAD");
    const char *library_path = env_get(envp, "LD_LIBRARY_PATH");
    const char *ca_file = env_get(envp, "SSL_CERT_FILE");
    const char *ca_dir = env_get(envp, "SSL_CERT_DIR");
    for (long i = 0; i < nenv; i++) {
        if ((preload && envp[i] + sizeof("LD_PRELOAD") == preload) ||
            (library_path && envp[i] + sizeof("LD_LIBRARY_PATH") == library_path))
            continue;
        const char *ca = 0;
        if (ca_file && envp[i] + sizeof("SSL_CERT_FILE") == ca_file) ca = ca_file;
        if (ca_dir && envp[i] + sizeof("SSL_CERT_DIR") == ca_dir) ca = ca_dir;
        if (ca && ca == ca_dir) {
            size_t key = (size_t)(ca - envp[i]), length = slen(ca) + 1;
            char *dirs = __builtin_alloca(length);
            char *setting = __builtin_alloca(key + length);
            for (size_t j = 0; j < key; j++) setting[j] = envp[i][j];
            for (size_t j = 0; j < length; j++) dirs[j] = ca[j];
            copy_guest_ca_dirs(setting + key, dirs, root);
            environment[count++] = setting;
            continue;
        }
        if (ca) {
            const char *guest = guest_root_path(root, ca);
            if (guest) {
                size_t key = (size_t)(ca - envp[i]), value = slen(guest) + 1;
                char *setting = __builtin_alloca(key + value);
                for (size_t j = 0; j < key; j++) setting[j] = envp[i][j];
                for (size_t j = 0; j < value; j++) setting[key + j] = guest[j];
                environment[count++] = setting;
                continue;
            }
        }
        environment[count++] = envp[i];
    }
    if (nargs > 0 && args[0]) {
        const char key[] = "PROOT_COMMAND_ARGV0=";
        size_t size = slen(args[0]) + 1;
        char *setting = __builtin_alloca(sizeof(key) - 1 + size);
        for (size_t i = 0; i < sizeof(key) - 1; i++) setting[i] = key[i];
        for (size_t i = 0; i < size; i++) setting[sizeof(key) - 1 + i] = args[0][i];
        environment[count++] = setting;
    }
    environment[count++] = "PROOT_REPORT_COMMAND_EXIT=1";
    environment[count] = 0;
    status = sys6(SYS_execve, (long)mapper, (long)command, (long)environment, 0, 0, 0);
    die("cannot start static ELF path mapper", mapper, status);
}


__attribute__((used, noreturn)) void ddexec_main(uintptr_t *sp) {
    long argc = (long)sp[0];
    char **argv = (char **)(sp + 1);
    char **envp = argv + argc + 1;
    long nenv = 0;
    while (envp[nenv]) nenv++;
    uintptr_t *auxv = (uintptr_t *)(envp + nenv + 1);
    long naux = 0;
    while (auxv[naux * 2] != AT_NULL) naux++;
    int reexec = is_self_exe((const char *)auxv_get(auxv, AT_EXECFN, 0));
    const char *path;
    char **args = argv + 2;
    long nargs = argc - 2;
    char interp_buf[4096];
    char hook_buf[4096];
    if (reexec) {
        path = env_get(envp, "DDNATV_REAL_EXE");
        if (!path || !path[0]) die("re-executed without DDNATV_REAL_EXE", 0, 0);
        args = argv;
        nargs = argc;
        const char *lib_path = env_get(envp, "DDNATV_LIBRARY_PATH");
        char prog_interp[256];
        interp_of(path, prog_interp, sizeof(prog_interp));
        if (prog_interp[0] && lib_path && lib_path[0]) {
            const char *ld_so = guest_interp(envp, prog_interp, interp_buf, sizeof(interp_buf));
            const char *hook = guest_interp(envp, "/usr/lib/libddnatv-hook.so", hook_buf, sizeof(hook_buf));
            if (hook != (const char *)hook_buf) hook = guest_interp(envp, "/lib/libddnatv-hook.so", hook_buf, sizeof(hook_buf));
            long n = argc > 1 ? argc - 1 : 0;
            char **v = (char **)__builtin_alloca((size_t)(n + 9) * sizeof(char *));
            long k = 0;
            v[k++] = (char *)ld_so;
            if (hook == (const char *)hook_buf) {
                v[k++] = (char *)"--preload";
                v[k++] = (char *)hook;
            }
            v[k++] = (char *)"--library-path";
            v[k++] = (char *)lib_path;
            v[k++] = (char *)"--argv0";
            v[k++] = argc > 0 ? argv[0] : (char *)path;
            v[k++] = (char *)path;
            for (long i = 0; i < n; i++) v[k++] = argv[1 + i];
            v[k] = 0;
            args = v;
            nargs = k;
            path = ld_so;
        }
    } else if (argc < 3) {
        die("usage: libddexec.so <file> <argv0> [args...]", 0, 0);
    } else {
        path = argv[1];
    }

    if (env_get(envp, "DDNATV_STATIC_MAPPER")) {
        const char *name = path;
        for (const char *p = path; *p; p++) if (*p == '/') name = p + 1;
        if (!seq(name, "ld-linux-aarch64.so.1")) {
            char program_interp[256];
            interp_of(path, program_interp, sizeof(program_interp));
            if (!program_interp[0]) dispatch_static(path, args, nargs, envp, nenv);
        }
    }

    uintptr_t page = auxv_get(auxv, AT_PAGESZ, 4096);
    struct image prog, interp;
    load(path, &prog, page);
    int has_interp = prog.interp[0] != 0;
    if (has_interp) load(reexec ? guest_interp(envp, prog.interp, interp_buf, sizeof(interp_buf)) : prog.interp, &interp, page);

    char static_home[4096], static_tmp[4096];
    const char *root = env_get(envp, "DDNATV_ROOT");
    const char *basename = path;
    for (const char *c = path; *c; c++) {
        if (*c == '/') basename = c + 1;
    }
    if (!has_interp && root && !seq(basename, "ld-linux-aarch64.so.1")) {
        replace_static_directory(envp, "HOME=/home/asl", sizeof("HOME=") - 1,
                                 root, static_home, sizeof(static_home));
        replace_static_directory(envp, "TMPDIR=/tmp", sizeof("TMPDIR=") - 1,
                                 root, static_tmp, sizeof(static_tmp));
    }

    // The new stack: argc, argv, envp and auxv as the kernel lays them out, below the current one.
    // The strings stay where the kernel put them.
    static const unsigned long replaced[] = {AT_PHDR, AT_PHENT, AT_PHNUM, AT_BASE, AT_ENTRY, AT_EXECFN};
    long nreplaced = (long)(sizeof(replaced) / sizeof(replaced[0]));
    long new_argc = nargs;
    long words = 1 + (new_argc + 1) + (nenv + 1) + (naux + nreplaced + 1) * 2;
    uintptr_t top = (uintptr_t)args < (uintptr_t)sp ? (uintptr_t)args : (uintptr_t)sp;
    uintptr_t *nsp = (uintptr_t *)((top - STACK_GAP - (uintptr_t)words * sizeof(uintptr_t)) & ~(uintptr_t)15);
    uintptr_t *w = nsp;
    *w++ = (uintptr_t)new_argc;
    for (long i = 0; i < new_argc; i++) *w++ = (uintptr_t)args[i];
    *w++ = 0;
    for (long i = 0; i < nenv; i++) *w++ = (uintptr_t)envp[i];
    *w++ = 0;
    for (long i = 0; i < naux; i++) {
        unsigned long type = auxv[i * 2];
        int skip = 0;
        for (long r = 0; r < nreplaced; r++)
            if (type == replaced[r]) skip = 1;
        if (skip) continue;
        *w++ = type;
        *w++ = auxv[i * 2 + 1];
    }
    *w++ = AT_PHDR;
    *w++ = prog.phdr;
    *w++ = AT_PHENT;
    *w++ = prog.phent;
    *w++ = AT_PHNUM;
    *w++ = prog.phnum;
    *w++ = AT_BASE;
    *w++ = has_interp ? interp.base : 0;
    *w++ = AT_ENTRY;
    *w++ = prog.entry;
    *w++ = AT_EXECFN;
    *w++ = (uintptr_t)path;
    *w++ = AT_NULL;
    *w++ = 0;

    uintptr_t entry = has_interp ? interp.entry : prog.entry;
    __asm__ volatile("mov sp, %0\n"
                     "mov x0, #0\n"
                     "br %1\n"
                     :
                     : "r"(nsp), "r"(entry)
                     : "memory");
    __builtin_unreachable();
}

__attribute__((naked, noreturn)) void _start(void) {
    __asm__ volatile("mov x0, sp\n"
                     "and sp, x0, #~15\n"
                     "bl ddexec_main\n");
}
