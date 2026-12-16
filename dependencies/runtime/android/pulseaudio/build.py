from pathlib import Path
import re, os, subprocess, concurrent.futures, tarfile, sys

# Run from repository root with a clean PulseAudio v17.0 checkout, sndfile and libltdl headers.
a = Path(__file__).resolve().parent
if (
    subprocess.check_output(
        ["git", "-C", "build/pa17", "rev-parse", "HEAD"], text=True
    ).strip()
    != "1f020889c9aa44ea0f63d7222e8c2b62c3f45f68"
):
    raise SystemExit("Expected PulseAudio 17.0")

s = Path("build/pa17/src")
w = Path("build/pa-out")
(w / "pulse").mkdir(exist_ok=True, parents=True)
cc = (
    Path(os.environ["ANDROID_HOME"])
    / "ndk/29.0.14206865/toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe"
)


def sources(p, v):
    return [
        p / f
        for f in re.findall(
            "'([^']+\\.c)'",
            re.search(
                "^" + v + r"_sources = \[(.*?)\]",
                (p / "meson.build").read_text(),
                re.M | re.S,
            )[1],
        )
    ]


def write(p, t):
    if not p.exists() or p.read_text() != t:
        p.write_text(t)


write(
    w / "pulse/version.h",
    re.sub(
        "@(PA_\\w+)@",
        lambda m: dict(
            PA_MAJOR="17", PA_MINOR="0", PA_API_VERSION="12", PA_PROTOCOL_VERSION="35"
        )[m[1]],
        (s / "pulse/version.h.in").read_text(),
    ),
)
config = (
    '#define PACKAGE "pulseaudio"\n#define PACKAGE_NAME PACKAGE\n#define PACKAGE_VERSION "17.0"\n'
    + "".join(
        "#define HAVE_" + v + " 1\n"
        for v in "ATOMIC_BUILTINS ATOMIC_BUILTINS_MEMORY_MODEL CLOCK_GETTIME FAST_64BIT_OPERATIONS SYS_RESOURCE_H MEMFD FSTAT FCHMOD FCHOWN UNAME SYS_UTSNAME_H PIPE SOCKETPAIR SETRESUID SETRESGID NETDB_H NETINET_TCP_H NETINET_IP_H SYMLINK LSTAT MEMFD_CREATE SIMPLEDB GETUID PTHREAD SYS_SOCKET_H SYS_UN_H NETINET_IN_H ARPA_INET_H SYS_IOCTL_H POLL_H SYS_POLL_H SYS_SELECT_H SYS_PRCTL_H FORK SETSID SIGACTION GETADDRINFO INET_NTOP INET_PTON GETTIMEOFDAY NANOSLEEP READLINK ACCEPT4 PIPE2 REGEX_H SYS_EVENTFD_H EVENTFD GETPWNAM_R GETGRGID_R SYS_MMAN_H SYS_WAIT_H SYS_TIME_H SYS_TYPES_H SYS_UIO_H POSIX_MEMALIGN STRTOF GETOPT_LONG DLADDR SCHED_H SYS_SYSCALL_H SYSLOG_H SYS_STAT_H UNISTD_H PWD_H GRP_H LOCALE_H LANGINFO_H".split()
    )
)
config += (
    "#define DISABLE_LIBTOOL_PRELOAD 1\n#define DISABLE_ORC 1\n#define GETGROUPS_T gid_t\n"
    + "".join(
        "#define PA_" + k + ' "' + v + '"\n'
        for k, v in dict(
            CFLAGS="-O2",
            SYSTEM_CONFIG_PATH="/etc/pulse",
            SOEXT=".so",
            ACCESS_GROUP="pulse-access",
            SYSTEM_USER="pulse",
            SYSTEM_GROUP="pulse",
            SYSTEM_RUNTIME_PATH="/run/pulse",
            SYSTEM_STATE_PATH="/var/lib/pulse",
            BINARY="libpulseaudio.so",
            DEFAULT_CONFIG_DIR="/etc/pulse",
            DLSEARCHPATH=".",
            MACHINE_ID="/etc/machine-id",
            MACHINE_ID_FALLBACK="/var/lib/dbus/machine-id",
        ).items()
    )
)
write(w / "config.h", config)
pc = s / "pulsecore"
libs = {
    "libpulsecommon-17.0": sources(s, "libpulsecommon")
    + [pc / (x + "-posix.c") for x in ["mutex", "poll", "thread", "semaphore"]],
    "libpulse": sources(s / "pulse", "libpulse"),
    "libpulsecore-17.0": sources(pc, "libpulsecore") + [pc / "database-simple.c"],
    "libprotocol-native": [pc / "protocol-native.c"],
    "module-native-protocol-unix": [s / "modules/module-protocol-stub.c"],
    "module-pipe-source": [s / "modules/module-pipe-source.c"],
    "module-aaudio-classic-sink": [a / "module-aaudio-sink.c"],
    "libpulseaudio": sources(s / "daemon", "pulseaudio"),
}
base = [str(cc), "--target=aarch64-linux-android35"]


def obj(f):
    return str(w / (f.stem + ".o"))


# Android app processes cannot call setresgid, even to reapply identical IDs.
caps = (s / "daemon/caps.c").read_text()
anchor = "    gid = getgid();"
if caps.count(anchor) != 1:
    sys.exit("Review Android identity handling for this PulseAudio version")
write(w / "caps.c", caps.replace(anchor, anchor + """
#ifdef __ANDROID__
    uid_t ru, eu, su;
    gid_t rg, eg, sg;
    if (uid != 0 && gid != 0 && getresuid(&ru, &eu, &su) == 0 &&
        getresgid(&rg, &eg, &sg) == 0 && ru == uid && eu == uid && su == uid &&
        rg == gid && eg == gid && sg == gid)
        return;
#endif
"""))
def compilefile(f):
    if f == s / "daemon/caps.c":
        f = w / "caps.c"
    flags = (
        ["-DUSE_PROTOCOL_NATIVE", "-DUSE_UNIX_SOCKETS"]
        if f.stem == "module-protocol-stub"
        else []
    )
    if f not in libs["libpulse"]:
        flags += ["-D__INCLUDED_FROM_PULSE_AUDIO"]
    if f.stem.startswith("module-"):
        flags += [
            "-DPA_MODULE_NAME="
            + (
                "module_native_protocol_unix"
                if "stub" in f.stem
                else (
                    "module_aaudio_classic_sink"
                    if "aaudio" in f.stem
                    else "module_pipe_source"
                )
            )
        ]
    p = subprocess.run(
        base
        + [
            "-c",
            "-fPIC",
            "-O2",
            "-DHAVE_CONFIG_H",
            "-D_GNU_SOURCE",
            "-I" + str(w),
            "-I" + str(s),
            "-I" + str(s / "daemon"),
            "-Ibuild/snd122/include",
            "-Ibuild/libtool-2.6.2/libltdl",
        ]
        + flags
        + [str(f), "-o", obj(f)],
        capture_output=True,
    )
    return p.stderr.decode(errors="replace") + (
        "error: " + str(f) if p.returncode else ""
    )


with concurrent.futures.ThreadPoolExecutor(8) as pool:
    log = "".join(pool.map(compilefile, sum(libs.values(), [])))
Path("build/pa-errors.log").write_text(log, encoding="utf8")
if "error:" in log:
    sys.exit("See build/pa-errors.log")
deps = []
for name, files in libs.items():
    subprocess.run(
        base
        + [
            "-pie" if name == "libpulseaudio" else "-shared",
            "-Wl,-z,max-page-size=16384,-soname," + name + ".so",
            "-s",
            "-L" + str(w),
            "-Lapp/src/main/jniLibs/arm64-v8a",
            "-o",
            str(w / (name + ".so")),
        ]
        + list(map(obj, files))
        + deps
        + ["-Wl,--as-needed", "-lsndfile", "-lltdl", "-lm", "-ldl", "-llog", "-laaudio"]
        + ([] if name == "libpulsecommon-17.0" else ["-Wl,-z,defs"]),
        check=True,
    )
    if name.startswith("lib"):
        deps += ["-l:" + name + ".so"]

with tarfile.open(w / "pulseaudio.tzst", "w:zst") as tar:
    for name in libs:
        if name.startswith(("libprotocol", "module-")):
            info = tar.gettarinfo(
                str(w / (name + ".so")), arcname="modules/arm64/" + name + ".so"
            )
            info.mtime = 0
            with (w / (name + ".so")).open("rb") as f:
                tar.addfile(info, f)
