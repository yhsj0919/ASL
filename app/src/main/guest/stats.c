/* ARM64 Linux, freestanding: no dependency on the Guest's libc or packages.
 * Separate host-only vsock channels for status, poweroff and first account setup.
 */
typedef unsigned long u64;
static long syscall6(long n, long a, long b, long c, long d, long e, long f) {
    register long x8 __asm__("x8") = n;
    register long x0 __asm__("x0") = a, x1 __asm__("x1") = b, x2 __asm__("x2") = c;
    register long x3 __asm__("x3") = d, x4 __asm__("x4") = e, x5 __asm__("x5") = f;
    __asm__ volatile("svc 0"
                     : "+r"(x0)
                     : "r"(x8), "r"(x1), "r"(x2), "r"(x3), "r"(x4), "r"(x5)
                     : "memory");
    return x0;
}
#define call(n, a, b, c) syscall6(n, (long)(a), (long)(b), (long)(c), 0, 0, 0)
static int append_number(char *buffer, int offset, u64 value) {
    char digits[24];
    int count = 0;
    do {
        digits[count++] = '0' + value % 10;
        value /= 10;
    } while (value);
    while (count)
        buffer[offset++] = digits[--count];
    return offset;
}
void entry(long *stack) {
    char **arguments = (char **)(stack + 1);
    int poweroff = stack[0] > 1 && arguments[1][0] == 'p';
    int account = stack[0] > 1 && arguments[1][0] == 'a';
    int share = stack[0] > 1 && arguments[1][0] == 's';
    /* sockaddr_vm: AF_VSOCK, port 4050, VMADDR_CID_ANY. */
    struct vsock_address {
        unsigned short family, reserved;
        unsigned int port, cid;
        char zero[4];
    } address = {40, 0, 4050, ~0U, {0}};
    if (poweroff)
        address.port = 4051;
    if (account)
        address.port = 4052;
    if (share) {
        address.port = 4054;
        call(34, -100, "/mnt/android", 0755);
    }
    long server = call(198, 40, 1, 0);
    if (server < 0 || call(200, server, &address, sizeof(address)) < 0 ||
        call(201, server, 4, 0) < 0)
        call(93, 1, 0, 0);
    if (account)
        call(64, 1, "ALR_ACCOUNT_WAITING\n", 20);
    int mounted = 0;
    for (;;) {
        struct vsock_address peer;
        unsigned int peer_size = sizeof(peer);
        long client = call(242, server, &peer, &peer_size);
        if (client == -4)
            continue; /* EINTR */
        if (client < 0)
            call(93, 1, 0, 0);
        if (peer.cid != 2) { /* VMADDR_CID_HOST; local Guest users are not the host. */
            call(57, client, 0, 0);
            continue;
        }
        if (share) {
            char command = 0;
            long result = -22;
            if (call(63, client, &command, 1) == 1) {
                if (command == 'U') {
                    result = call(39, "/mnt/android", 2, 0);
                    if (result == -22) result = 0; /* Already unmounted. */
                    if (result == 0) mounted = 0;
                } else if (command == 'S') {
                    result = mounted ? 0 : -2;
                } else if (command == 'M' || command == 'W') {
                    const char prefix[] = "trans=fd,version=9p2000.L,cache=none,access=any,rfdno=";
                    char options[100];
                    for (int i = 0; i < sizeof(prefix) - 1; i++) options[i] = prefix[i];
                    int end = append_number(options, sizeof(prefix) - 1, client);
                    const char suffix[] = ",wfdno=";
                    for (int i = 0; i < sizeof(suffix) - 1; i++) options[end++] = suffix[i];
                    end = append_number(options, end, client);
                    options[end] = 0;
                    result = syscall6(40, (long)"android", (long)"/mnt/android", (long)"9p",
                                      command == 'M' ? 15 : 14, (long)options, 0);
                    mounted = result == 0;
                }
            }
            /* A successful mount owns its own reference to the stream. */
            if (result != 0 || (command != 'M' && command != 'W')) {
                char reply = result == 0 ? 'K' : 'E';
                syscall6(206, client, (long)&reply, 1, 0x4000, 0, 0);
            }
            call(57, client, 0, 0);
            continue;
        }
        if (account) {
            char credentials[1024];
            int length = 0, lines = 0;
            while (length < sizeof(credentials) && lines < 2) {
                long count = call(63, client, credentials + length, sizeof(credentials) - length);
                if (count <= 0)
                    break;
                for (int i = 0; i < count; i++)
                    if (credentials[length + i] == '\n')
                        lines++;
                length += count;
            }
            if (lines == 2) {
                long file = syscall6(56, -100, (long)"/run/alr-account.tmp", 577, 0600, 0, 0);
                if (file >= 0) {
                    long written = call(64, file, credentials, length);
                    call(57, file, 0, 0);
                    if (written == length)
                        syscall6(38, -100, (long)"/run/alr-account.tmp", -100,
                                 (long)"/run/alr-account", 0, 0);
                }
            }
            for (int i = 0; i < sizeof(credentials); i++)
                ((volatile char *)credentials)[i] = 0;
            call(57, client, 0, 0);
            call(93, 0, 0, 0);
        }
        if (poweroff) {
            char command;
            if (call(63, client, &command, 1) == 1 && command == 'P') {
                const char reply[] = "ALR_POWEROFF_ACCEPTED\n";
                syscall6(206, client, (long)reply, sizeof(reply) - 1, 0x4000, 0, 0);
                call(129, 1, 38, 0); /* systemd SIGRTMIN+4: orderly poweroff. */
            }
            call(57, client, 0, 0);
            continue;
        }
        long filesystem[32];
        char reply[96] = "ALR_STATS_1 ";
        int length = 12;
        if (call(43, "/", filesystem, 0) == 0) {
            length = append_number(reply, 12, (u64)filesystem[1] * filesystem[2]);
            reply[length++] = ' ';
            length = append_number(reply, length, (u64)filesystem[1] * filesystem[4]);
            reply[length++] = '\n';
        } else {
            reply[11] = 'E';
            reply[12] = '\n';
            length = 13;
        }
        long sent = 0;
        while (sent < length) {
            /* MSG_NOSIGNAL: a host closing its socket must not kill the service. */
            long result = syscall6(206, client, (long)(reply + sent), length - sent, 0x4000, 0, 0);
            if (result <= 0)
                break;
            sent += result;
        }
        call(57, client, 0, 0);
    }
}
