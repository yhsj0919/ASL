# Guest storage snapshot v1

The Android owner connects through VirtualMachine.connectVsock(4050). The Guest accepts the connection, samples statfs("/"), sends one ASCII line, and closes it:

```
ALR_STATS_1 <filesystem-total-bytes> <available-bytes>\n
```

The available count is f_bavail, so filesystem reservations are excluded. Port 4050 is read-only; it accepts no commands or paths. The ARM64 Linux executable is built from app/src/main/guest with the installed Android NDK, using raw Linux syscalls and no libc. APK generation rebuilds it from source. Channels use vsock rather than TCP and accept only host CID 2. The Android AVF manager restricts the VM handle to its owner.

## First account, port 4052

Only the first system setup starts the account receiver. The Android app sends a validated username, newline, UTF-8 password, newline. The bounded receiver writes an atomic mode-0600 file under Guest tmpfs /run and exits. The setup script consumes and deletes it, passes the password to chpasswd through stdin, then unsets the variable. Passwords are never console commands, log output, Android preferences, disk-image provisioning files, or command arguments. On Android the credentials remain in memory only until setup completes or the VM is released; the transmitted byte buffer is cleared after use. The Guest persists the normal password hash in /etc/shadow.

The Guest reports ALR_ACCOUNT_READY:<username> after account setup has synced. The Android app persists only the username. sudo uses the normal Debian password policy; no NOPASSWD rule is installed.

## Orderly poweroff, port 4051

A separate root systemd service accepts the single byte P from the host, replies ALR_POWEROFF_ACCEPTED and sends systemd SIGRTMIN+4 (Linux/glibc signal 38). This starts the normal poweroff target. Android waits for AVF to report the VM stopped before deleting metadata. A timeout reports failure and leaves the VM intact; it does not silently force-stop a systemd VM.

The app imposes a socket receive timeout, reports unavailable metrics explicitly, and labels retained samples as last-run values after stop or connection failure. Android filesystem allocation uses stat.st_blocks × 512; logical image size and Android partition free space are separate values. No free-space value is inferred from sparse allocation.
