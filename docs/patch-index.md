# 全量补丁索引

本页按仓库目录列出补丁。说明取自补丁的邮件标题，缺少标题时使用文件名。正式构建和逐项版本对应关系参见[依赖版本与补丁清单](dependencies-and-patches.md)。

## dependencies/patches/libva

- [0001-wayland-explicit-asl-driver.patch](../dependencies/patches/libva/0001-wayland-explicit-asl-driver.patch) · wayland explicit asl driver
- [0002-drm-opt-in-mali-video-carrier.patch](../dependencies/patches/libva/0002-drm-opt-in-mali-video-carrier.patch) · drm opt in mali video carrier

## dependencies/patches/native

- [asl-close-focused-or-visible.patch](../dependencies/patches/native/asl-close-focused-or-visible.patch) · 外壳关闭支持没有键盘焦点的同会话顶层窗口
- [asl-close-visible-toplevel.patch](../dependencies/patches/native/asl-close-visible-toplevel.patch) · asl close visible toplevel
- [asl-compositor-runtime-path.patch](../dependencies/patches/native/asl-compositor-runtime-path.patch) · asl compositor runtime path
- [asl-compositor-stop.patch](../dependencies/patches/native/asl-compositor-stop.patch) · asl compositor stop
- [asl-malibridge-wayland-direct.patch](../dependencies/patches/native/asl-malibridge-wayland-direct.patch) · MaliBridge Wayland RGB 直显与回退
- [asl-floating-effects.patch](../dependencies/patches/native/asl-floating-effects.patch) · asl floating effects
- [asl-text-input-focus.patch](../dependencies/patches/native/asl-text-input-focus.patch) · asl text input focus
- [asl-wayland-startup-dialog.patch](../dependencies/patches/native/asl-wayland-startup-dialog.patch) · asl wayland startup dialog
- [asl-x11-startup-dialog.patch](../dependencies/patches/native/asl-x11-startup-dialog.patch) · asl x11 startup dialog
- [asl-xdg-popup.patch](../dependencies/patches/native/asl-xdg-popup.patch) · asl xdg popup
- [asl-wayland-callback-only.patch](../dependencies/patches/native/asl-wayland-callback-only.patch) · 独立 DMA-BUF 子窗口在无视觉更新时单独派发帧回调，应用于弹窗补丁之后

## dependencies/patches/native/tools/comet

- [droiddeck.patch](../dependencies/patches/native/tools/comet/droiddeck.patch) · droiddeck

## dependencies/patches/native/tools/desktop-kde/patches

- [0001-respect-nested-desktop-scale.patch](../dependencies/patches/native/tools/desktop-kde/patches/0001-respect-nested-desktop-scale.patch) · respect nested desktop scale
- [0002-select-explicit-nested-render-node.patch](../dependencies/patches/native/tools/desktop-kde/patches/0002-select-explicit-nested-render-node.patch) · select explicit nested render node
- [0003-forward-nested-scroll-source.patch](../dependencies/patches/native/tools/desktop-kde/patches/0003-forward-nested-scroll-source.patch) · forward nested scroll source

## dependencies/patches/native/tools/directaudio

- [microphone-toggle.patch](../dependencies/patches/native/tools/directaudio/microphone-toggle.patch) · microphone toggle

## dependencies/patches/native/tools/dxvk/patches

- [0001-check-direct3d-bc-formats.patch](../dependencies/patches/native/tools/dxvk/patches/0001-check-direct3d-bc-formats.patch) · check direct3d bc formats
- [0002-present-semaphore-per-swapchain-image.patch](../dependencies/patches/native/tools/dxvk/patches/0002-present-semaphore-per-swapchain-image.patch) · present semaphore per swapchain image
- [0003-hud-explicit-r8-texel-format.patch](../dependencies/patches/native/tools/dxvk/patches/0003-hud-explicit-r8-texel-format.patch) · hud explicit r8 texel format
- [0004-d3d9-force-single-sample.patch](../dependencies/patches/native/tools/dxvk/patches/0004-d3d9-force-single-sample.patch) · d3d9 force single sample

## dependencies/patches/native/tools/fex/patches

- [0001-openat2-enosys-fallback.patch](../dependencies/patches/native/tools/fex/patches/0001-openat2-enosys-fallback.patch) · openat2 enosys fallback
- [0002-thunkgen-newer-clang.patch](../dependencies/patches/native/tools/fex/patches/0002-thunkgen-newer-clang.patch) · thunkgen newer clang
- [0003-allocator32-map32bit-exhaustion.patch](../dependencies/patches/native/tools/fex/patches/0003-allocator32-map32bit-exhaustion.patch) · allocator32 map32bit exhaustion
- [0004-auxv-at-platform.patch](../dependencies/patches/native/tools/fex/patches/0004-auxv-at-platform.patch) · auxv at platform
- [0005-gl-thunk-forward-x-errors.patch](../dependencies/patches/native/tools/fex/patches/0005-gl-thunk-forward-x-errors.patch) · gl thunk forward x errors
- [0006-smc-alias-of-code-created-after-translation.patch](../dependencies/patches/native/tools/fex/patches/0006-smc-alias-of-code-created-after-translation.patch) · smc alias of code created after translation
- [0007-cmake-install-code-without-depends.patch](../dependencies/patches/native/tools/fex/patches/0007-cmake-install-code-without-depends.patch) · cmake install code without depends
- [0008-signal-return-restores-syscall-state.patch](../dependencies/patches/native/tools/fex/patches/0008-signal-return-restores-syscall-state.patch) · signal return restores syscall state
- [0009-signal-handler-escape-frees-host-stack.patch](../dependencies/patches/native/tools/fex/patches/0009-signal-handler-escape-frees-host-stack.patch) · signal handler escape frees host stack
- [0010-syscall-exit-resets-host-stack.patch](../dependencies/patches/native/tools/fex/patches/0010-syscall-exit-resets-host-stack.patch) · syscall exit resets host stack
- [0011-thunk-calls-mark-spilled-state.patch](../dependencies/patches/native/tools/fex/patches/0011-thunk-calls-mark-spilled-state.patch) · thunk calls mark spilled state
- [0012-signal-return-applies-guest-registers.patch](../dependencies/patches/native/tools/fex/patches/0012-signal-return-applies-guest-registers.patch) · signal return applies guest registers
- [0013-path-syscalls-through-libc.patch](../dependencies/patches/native/tools/fex/patches/0013-path-syscalls-through-libc.patch) · path syscalls through libc
- [0014-guest-preload-drops-host-libraries.patch](../dependencies/patches/native/tools/fex/patches/0014-guest-preload-drops-host-libraries.patch) · guest preload drops host libraries
- [0015-gl-thunk-overlays-libopengl.patch](../dependencies/patches/native/tools/fex/patches/0015-gl-thunk-overlays-libopengl.patch) · gl thunk overlays libopengl
- [0016-identity-syscalls-through-libc.patch](../dependencies/patches/native/tools/fex/patches/0016-identity-syscalls-through-libc.patch) · identity syscalls through libc
- [0017-fd-exec-keeps-argv0-and-path.patch](../dependencies/patches/native/tools/fex/patches/0017-fd-exec-keeps-argv0-and-path.patch) · fd exec keeps argv0 and path
- [0018-socket-credentials-through-libc.patch](../dependencies/patches/native/tools/fex/patches/0018-socket-credentials-through-libc.patch) · socket credentials through libc

## dependencies/patches/native/tools/gamescope/patches

- [0002-steamcompmgr-fallback-appid-focus.patch](../dependencies/patches/native/tools/gamescope/patches/0002-steamcompmgr-fallback-appid-focus.patch) · steamcompmgr: fallback focus to GAMESCOPE_FALLBACK_APPID
- [0009-fix-arm64-steam-night-mode.patch](../dependencies/patches/native/tools/gamescope/patches/0009-fix-arm64-steam-night-mode.patch) · steamcompmgr: work around ARM64 Steam night mode property
- [0019-steamcompmgr-arm64-virtual-white.patch](../dependencies/patches/native/tools/gamescope/patches/0019-steamcompmgr-arm64-virtual-white.patch) · steamcompmgr: recover the virtual white y on ARM64
- [0020-color-p3-red-is-wide-gamut.patch](../dependencies/patches/native/tools/gamescope/patches/0020-color-p3-red-is-wide-gamut.patch) · color: count a DCI-P3 red as wide gamut
- [0100-realtime-queue-and-gamepad-cursor.patch](../dependencies/patches/native/tools/gamescope/patches/0100-realtime-queue-and-gamepad-cursor.patch) · realtime queue and gamepad cursor
- [0101-nested-wayland-cursor-routing.patch](../dependencies/patches/native/tools/gamescope/patches/0101-nested-wayland-cursor-routing.patch) · nested wayland cursor routing
- [0110-wayland-backend-touch.patch](../dependencies/patches/native/tools/gamescope/patches/0110-wayland-backend-touch.patch) · wayland backend touch
- [0111-wayland-pointer-warps-in-passthrough.patch](../dependencies/patches/native/tools/gamescope/patches/0111-wayland-pointer-warps-in-passthrough.patch) · wayland pointer warps in passthrough
- [0112-restore-iconified-game-on-resume.patch](../dependencies/patches/native/tools/gamescope/patches/0112-restore-iconified-game-on-resume.patch) · steamcompmgr: restore a game that minimized itself behind the Steam menu
- [0114-take-override-redirect-from-mapnotify.patch](../dependencies/patches/native/tools/gamescope/patches/0114-take-override-redirect-from-mapnotify.patch) · steamcompmgr: take override-redirect from MapNotify
- [0115-limiter-paces-per-window.patch](../dependencies/patches/native/tools/gamescope/patches/0115-limiter-paces-per-window.patch) · limiter paces per window
- [0116-hold-overlay-repaint-for-next-frame.patch](../dependencies/patches/native/tools/gamescope/patches/0116-hold-overlay-repaint-for-next-frame.patch) · hold overlay repaint for next frame
- [0116-release-cursor-shm-buffers.patch](../dependencies/patches/native/tools/gamescope/patches/0116-release-cursor-shm-buffers.patch) · release cursor shm buffers
- [0117-wsi-cache-present-bypass-check.patch](../dependencies/patches/native/tools/gamescope/patches/0117-wsi-cache-present-bypass-check.patch) · wsi cache present bypass check
- [0118-wayland-signed-plane-positions.patch](../dependencies/patches/native/tools/gamescope/patches/0118-wayland-signed-plane-positions.patch) · wayland signed plane positions
- [0119-wsi-default-images-under-limiter.patch](../dependencies/patches/native/tools/gamescope/patches/0119-wsi-default-images-under-limiter.patch) · wsi default images under limiter
- [0120-nested-refresh-follows-host.patch](../dependencies/patches/native/tools/gamescope/patches/0120-nested-refresh-follows-host.patch) · nested refresh follows host
- [0121-override-content-skip-toplevel-walk.patch](../dependencies/patches/native/tools/gamescope/patches/0121-override-content-skip-toplevel-walk.patch) · override content skip toplevel walk
- [0122-wayland-wake-after-host-events.patch](../dependencies/patches/native/tools/gamescope/patches/0122-wayland-wake-after-host-events.patch) · wayland wake after host events
- [0123-commit-fence-lifetime-upstream.patch](../dependencies/patches/native/tools/gamescope/patches/0123-commit-fence-lifetime-upstream.patch) · commit fence lifetime upstream
- [0124-commit-done-at-import.patch](../dependencies/patches/native/tools/gamescope/patches/0124-commit-done-at-import.patch) · commit done at import
- [0125-droiddeck-hud-frame-times.patch](../dependencies/patches/native/tools/gamescope/patches/0125-droiddeck-hud-frame-times.patch) · droiddeck hud frame times
- [0126-topmost-focus-outranks-other-process-override.patch](../dependencies/patches/native/tools/gamescope/patches/0126-topmost-focus-outranks-other-process-override.patch) · topmost focus outranks other process override
- [0127-relative-mouse-convar.patch](../dependencies/patches/native/tools/gamescope/patches/0127-relative-mouse-convar.patch) · relative mouse convar
- [0128-relative-mouse-any-constraint.patch](../dependencies/patches/native/tools/gamescope/patches/0128-relative-mouse-any-constraint.patch) · relative mouse any constraint
- [0129-release-lock-at-the-game-pointer.patch](../dependencies/patches/native/tools/gamescope/patches/0129-release-lock-at-the-game-pointer.patch) · release lock at the game pointer
- [0130-fit-x-screen-to-larger-fullscreen-window.patch](../dependencies/patches/native/tools/gamescope/patches/0130-fit-x-screen-to-larger-fullscreen-window.patch) · fit x screen to larger fullscreen window
- [0131-follow-game-pointer-warps.patch](../dependencies/patches/native/tools/gamescope/patches/0131-follow-game-pointer-warps.patch) · follow game pointer warps
- [0132-follow-game-window-mode.patch](../dependencies/patches/native/tools/gamescope/patches/0132-follow-game-window-mode.patch) · follow game window mode
- [0133-constraint-relative-when-held.patch](../dependencies/patches/native/tools/gamescope/patches/0133-constraint-relative-when-held.patch) · constraint relative when held
- [0134-touch-click-press-once.patch](../dependencies/patches/native/tools/gamescope/patches/0134-touch-click-press-once.patch) · touch click press once
- [0135-wayland-overlay-plane-limit.patch](../dependencies/patches/native/tools/gamescope/patches/0135-wayland-overlay-plane-limit.patch) · wayland overlay plane limit
- [0136-composite-into-released-output-images.patch](../dependencies/patches/native/tools/gamescope/patches/0136-composite-into-released-output-images.patch) · composite into released output images
- [0137-wayland-backend-host-refresh-rates.patch](../dependencies/patches/native/tools/gamescope/patches/0137-wayland-backend-host-refresh-rates.patch) · wayland backend host refresh rates
- [0138-limiter-even-cadence.patch](../dependencies/patches/native/tools/gamescope/patches/0138-limiter-even-cadence.patch) · limiter even cadence
- [0139-hdr-switch-live.patch](../dependencies/patches/native/tools/gamescope/patches/0139-hdr-switch-live.patch) · hdr switch live
- [0140-focus-follows-window-opacity.patch](../dependencies/patches/native/tools/gamescope/patches/0140-focus-follows-window-opacity.patch) · focus follows window opacity
- [0141-nested-mouse-moves-when-touch-is-disabled.patch](../dependencies/patches/native/tools/gamescope/patches/0141-nested-mouse-moves-when-touch-is-disabled.patch) · nested mouse moves when touch is disabled
- [0900-enhanced-frame-diagnostics.patch](../dependencies/patches/native/tools/gamescope/patches/0900-enhanced-frame-diagnostics.patch) · enhanced frame diagnostics
- [0920-nested-swapchain-capability-fallback.patch](../dependencies/patches/native/tools/gamescope/patches/0920-nested-swapchain-capability-fallback.patch) · nested swapchain capability fallback
- [0921-powervr-single-pixel-rcas.patch](../dependencies/patches/native/tools/gamescope/patches/0921-powervr-single-pixel-rcas.patch) · powervr single pixel rcas
- [0922-powervr-linear-dmabuf-import.patch](../dependencies/patches/native/tools/gamescope/patches/0922-powervr-linear-dmabuf-import.patch) · powervr linear dmabuf import
- [0923-powervr-rgba-copy-surface.patch](../dependencies/patches/native/tools/gamescope/patches/0923-powervr-rgba-copy-surface.patch) · powervr rgba copy surface
- [0924-sdl-preserve-explicit-refresh.patch](../dependencies/patches/native/tools/gamescope/patches/0924-sdl-preserve-explicit-refresh.patch) · sdl preserve explicit refresh
- [0925-sdl-wait-before-present.patch](../dependencies/patches/native/tools/gamescope/patches/0925-sdl-wait-before-present.patch) · sdl wait before present
- [0926-explicit-sync-switch.patch](../dependencies/patches/native/tools/gamescope/patches/0926-explicit-sync-switch.patch) · explicit sync switch
- [0927-shm-buffers-upload-every-commit.patch](../dependencies/patches/native/tools/gamescope/patches/0927-shm-buffers-upload-every-commit.patch) · shm buffers upload every commit
- [0928-robustness2-optional.patch](../dependencies/patches/native/tools/gamescope/patches/0928-robustness2-optional.patch) · robustness2 optional
- [0929-log-failing-compute-pipeline.patch](../dependencies/patches/native/tools/gamescope/patches/0929-log-failing-compute-pipeline.patch) · log failing compute pipeline
- [0930-composite-without-immutable-ycbcr-samplers.patch](../dependencies/patches/native/tools/gamescope/patches/0930-composite-without-immutable-ycbcr-samplers.patch) · composite without immutable ycbcr samplers
- [0931-memory-type-fallback-keep-probe.patch](../dependencies/patches/native/tools/gamescope/patches/0931-memory-type-fallback-keep-probe.patch) · memory type fallback keep probe
- [0932-name-hung-up-waitable.patch](../dependencies/patches/native/tools/gamescope/patches/0932-name-hung-up-waitable.patch) · name hung up waitable
- [0933-flippable-image-unexportable-modifiers.patch](../dependencies/patches/native/tools/gamescope/patches/0933-flippable-image-unexportable-modifiers.patch) · flippable image unexportable modifiers
- [0934-flippable-image-no-backend-modifiers.patch](../dependencies/patches/native/tools/gamescope/patches/0934-flippable-image-no-backend-modifiers.patch) · flippable image no backend modifiers
- [0935-flippable-image-linear-when-driver-rejects-all.patch](../dependencies/patches/native/tools/gamescope/patches/0935-flippable-image-linear-when-driver-rejects-all.patch) · flippable image linear when driver rejects all

## dependencies/patches/native/tools/hybris

- [powervr-hal-version.patch](../dependencies/patches/native/tools/hybris/powervr-hal-version.patch) · powervr hal version

## dependencies/patches/native/tools/hybris/patches

- [0001-dxvk-bc-profile.patch](../dependencies/patches/native/tools/hybris/patches/0001-dxvk-bc-profile.patch) · dxvk bc profile

## dependencies/patches/native/tools/proot/patches

- [0001-tracee-lookup-by-pid.patch](../dependencies/patches/native/tools/proot/patches/0001-tracee-lookup-by-pid.patch) · tracee: find tracees by pid, and sweep only after a
- [0002-canon-resolve-parent-at-once.patch](../dependencies/patches/native/tools/proot/patches/0002-canon-resolve-parent-at-once.patch) · canon: resolve a deep parent directory at once, and skip the
- [0003-clone3-flags-read-guard.patch](../dependencies/patches/native/tools/proot/patches/0003-clone3-flags-read-guard.patch) · tracee: keep a thread's inherited clone flags when clone3's
- [0004-seccomp-filter-by-argument.patch](../dependencies/patches/native/tools/proot/patches/0004-seccomp-filter-by-argument.patch) · seccomp: trace prctl, setrlimit and prlimit64 only for the
- [0005-seccomp-skip-unneeded-sysexit.patch](../dependencies/patches/native/tools/proot/patches/0005-seccomp-skip-unneeded-sysexit.patch) · seccomp: answer a stop's flags from its registers and skip
- [0006-clone3-exit-signal.patch](../dependencies/patches/native/tools/proot/patches/0006-clone3-exit-signal.patch) · tracee: take a clone3 child's exit signal from struct
- [0007-proc-self-thread-group.patch](../dependencies/patches/native/tools/proot/patches/0007-proc-self-thread-group.patch) · proc: name a thread's /proc/self by its thread group and
- [0008-fchmodat2-openat2.patch](../dependencies/patches/native/tools/proot/patches/0008-fchmodat2-openat2.patch) · syscall: translate fchmodat2, send openat2 callers to openat,
- [0009-tracee-relatives-sweep.patch](../dependencies/patches/native/tools/proot/patches/0009-tracee-relatives-sweep.patch) · tracee: sweep relatives only for tracees that have some,
- [0010-new-mount-api-enosys.patch](../dependencies/patches/native/tools/proot/patches/0010-new-mount-api-enosys.patch) · syscall: answer the new mount API with ENOSYS
- [0011-kompat-utsname-only.patch](../dependencies/patches/native/tools/proot/patches/0011-kompat-utsname-only.patch) · kompat: only trace the utsname calls when no older kernel is
- [0012-android-hardlink-denial.patch](../dependencies/patches/native/tools/proot/patches/0012-android-hardlink-denial.patch) · syscall: work around Android's denial of hard links
- [0012-fake_id0-identity-only.patch](../dependencies/patches/native/tools/proot/patches/0012-fake_id0-identity-only.patch) · fake_id0: only trace the set*id and xattr calls when the ids
- [0013-seccomp-ioctl-by-request-and-kernel-exit-stops.patch](../dependencies/patches/native/tools/proot/patches/0013-seccomp-ioctl-by-request-and-kernel-exit-stops.patch) · seccomp: trace ioctl by request, drop exit stops the kernel
- [0014-fastpath-trampoline.patch](../dependencies/patches/native/tools/proot/patches/0014-fastpath-trampoline.patch) · fastpath: let translated syscalls from the tracee's trampoline
- [0015-lost-fork-events.patch](../dependencies/patches/native/tools/proot/patches/0015-lost-fork-events.patch) · recover zero child IDs, resolving ambiguous threads at clone exit
- [0015-statx-mnt-id-fdinfo.patch](../dependencies/patches/native/tools/proot/patches/0015-statx-mnt-id-fdinfo.patch) · statx: supply mount IDs on kernels before 5.8
- [0016-robust-list-from-seccomp.patch](../dependencies/patches/native/tools/proot/patches/0016-robust-list-from-seccomp.patch) · seccomp: answer get_robust_list with the head set_robust_list
- [0017-android-execstack-denial.patch](../dependencies/patches/native/tools/proot/patches/0017-android-execstack-denial.patch) · syscall: work around Android's denial of executable stacks
- [0018-syscall-handler-profile.patch](../dependencies/patches/native/tools/proot/patches/0018-syscall-handler-profile.patch) · syscall handler profile
- [0019-openat2-emulation.patch](../dependencies/patches/native/tools/proot/patches/0019-openat2-emulation.patch) · syscall: emulate openat2 through a translated openat
- [0020-l2s-visible-exe.patch](../dependencies/patches/native/tools/proot/patches/0020-l2s-visible-exe.patch) · execve: show the linked name as /proc/self/exe for
- [0021-fake-root-real-fifo-errors.patch](../dependencies/patches/native/tools/proot/patches/0021-fake-root-real-fifo-errors.patch) · fake_id0: report real errors for FIFO and socket mknod
- [0022-fake-root-statx-owners.patch](../dependencies/patches/native/tools/proot/patches/0022-fake-root-statx-owners.patch) · fake_id0: keep the statx exit stop so owners stay faked
- [0023-reused-pid-new-child.patch](../dependencies/patches/native/tools/proot/patches/0023-reused-pid-new-child.patch) · tracee: replace a stale tracee when the kernel reuses its pid
- [0024-execveat-absolute-path.patch](../dependencies/patches/native/tools/proot/patches/0024-execveat-absolute-path.patch) · syscall: run an execveat with an absolute path like execve
- [0025-fastpath-trampoline-sigsys-enosys.patch](../dependencies/patches/native/tools/proot/patches/0025-fastpath-trampoline-sigsys-enosys.patch) · fastpath: answer a host-refused trampoline syscall with ENOSYS
- [0026-arm64-kernel-program-layout.patch](../dependencies/patches/native/tools/proot/patches/0026-arm64-kernel-program-layout.patch) · arm64 kernel program layout
- [0027-guest-seccomp-sigsys.patch](../dependencies/patches/native/tools/proot/patches/0027-guest-seccomp-sigsys.patch) · seccomp: hand a guest filter's own SIGSYS back to the guest
- [0028-fchdir-open-directory.patch](../dependencies/patches/native/tools/proot/patches/0028-fchdir-open-directory.patch) · fchdir: take the path of the open directory instead of resolving
- [0029-proc-pid-root-guest.patch](../dependencies/patches/native/tools/proot/patches/0029-proc-pid-root-guest.patch) · proc pid root guest

## dependencies/patches/native/tools/ubuntu/patches/kwin

- [0001-respect-nested-desktop-scale.patch](../dependencies/patches/native/tools/ubuntu/patches/kwin/0001-respect-nested-desktop-scale.patch) · Respect nested desktop scale
- [0002-select-explicit-nested-render-node.patch](../dependencies/patches/native/tools/ubuntu/patches/kwin/0002-select-explicit-nested-render-node.patch) · Select explicit nested render node
- [0003-forward-nested-scroll-source.patch](../dependencies/patches/native/tools/ubuntu/patches/kwin/0003-forward-nested-scroll-source.patch) · Forward nested scroll source
- [0004-keep-tranches-of-the-main-device.patch](../dependencies/patches/native/tools/ubuntu/patches/kwin/0004-keep-tranches-of-the-main-device.patch) · Keep dmabuf tranches that target the main device

## dependencies/patches/native/tools/ubuntu/patches/mesa

- [0001-turnip-kgsl-allow-khr-display.patch](../dependencies/patches/native/tools/ubuntu/patches/mesa/0001-turnip-kgsl-allow-khr-display.patch) · turnip/kgsl: keep the GPU when VK_KHR_display is enabled
- [0002-turnip-kgsl-accept-ubwc-5-and-6.patch](../dependencies/patches/native/tools/ubuntu/patches/mesa/0002-turnip-kgsl-accept-ubwc-5-and-6.patch) · turnip/kgsl: accept UBWC 5 and 6
- [0003-turnip-kgsl-report-device-numbers-for-wsi.patch](../dependencies/patches/native/tools/ubuntu/patches/mesa/0003-turnip-kgsl-report-device-numbers-for-wsi.patch) · turnip/kgsl: report the KGSL device numbers for WSI
- [0004-zink-recreate-every-sampler-view-surface-on-rebind.patch](../dependencies/patches/native/tools/ubuntu/patches/mesa/0004-zink-recreate-every-sampler-view-surface-on-rebind.patch) · zink: recreate every sampler view surface on rebind
- [0005-zink-check-zs-aspect-before-creating-zs-view.patch](../dependencies/patches/native/tools/ubuntu/patches/mesa/0005-zink-check-zs-aspect-before-creating-zs-view.patch) · zink: check Z/S aspect before creating Z/S image view
- [0006-egl-report-accelerated-zink-without-drm.patch](../dependencies/patches/native/tools/ubuntu/patches/mesa/0006-egl-report-accelerated-zink-without-drm.patch) · egl report accelerated zink without drm
- [0007-egl-retain-wayland-kopper-without-drm.patch](../dependencies/patches/native/tools/ubuntu/patches/mesa/0007-egl-retain-wayland-kopper-without-drm.patch) · egl retain wayland kopper without drm
- [0008-dri-retry-shared-images-with-linear-modifier.patch](../dependencies/patches/native/tools/ubuntu/patches/mesa/0008-dri-retry-shared-images-with-linear-modifier.patch) · dri retry shared images with linear modifier
- [0009-zink-disable-msrtss-on-panvk.patch](../dependencies/patches/native/tools/ubuntu/patches/mesa/0009-zink-disable-msrtss-on-panvk.patch) · zink: disable MSRTSS on PanVK
- [0010-egl-retry-wayland-zink-without-drm.patch](../dependencies/patches/native/tools/ubuntu/patches/mesa/0010-egl-retry-wayland-zink-without-drm.patch) · egl retry wayland zink without drm
- [0011-egl-opt-in-mali-video-carrier.patch](../dependencies/patches/native/tools/ubuntu/patches/mesa/0011-egl-opt-in-mali-video-carrier.patch) · egl opt in mali video carrier
- [manet-kbase-csf-error-snapshot.patch](../dependencies/patches/native/tools/ubuntu/patches/mesa/manet-kbase-csf-error-snapshot.patch) · manet kbase csf error snapshot

## dependencies/patches/native/tools/uvc

- [libuvc-submit-failure.patch](../dependencies/patches/native/tools/uvc/libuvc-submit-failure.patch) · libuvc submit failure

## dependencies/patches/native/tools/venus

- [measure-acquire-locks.patch](../dependencies/patches/native/tools/venus/measure-acquire-locks.patch) · measure acquire locks
- [measure-present.patch](../dependencies/patches/native/tools/venus/measure-present.patch) · measure present
- [mesa-venus-vtest.patch](../dependencies/patches/native/tools/venus/mesa-venus-vtest.patch) · mesa venus vtest
- [mesa-wsi-cached-types.patch](../dependencies/patches/native/tools/venus/mesa-wsi-cached-types.patch) · mesa wsi cached types
- [mesa-wsi-readback-lock.patch](../dependencies/patches/native/tools/venus/mesa-wsi-readback-lock.patch) · mesa wsi readback lock
- [virglrenderer-android.patch](../dependencies/patches/native/tools/venus/virglrenderer-android.patch) · virglrenderer android
- [virglrenderer-destroy-mutex-after-objects.patch](../dependencies/patches/native/tools/venus/virglrenderer-destroy-mutex-after-objects.patch) · virglrenderer destroy mutex after objects
- [virglrenderer-destroy-unknown-pipeline.patch](../dependencies/patches/native/tools/venus/virglrenderer-destroy-unknown-pipeline.patch) · virglrenderer destroy unknown pipeline
- [virglrenderer-measure-ring.patch](../dependencies/patches/native/tools/venus/virglrenderer-measure-ring.patch) · virglrenderer measure ring

## dependencies/patches/native/tools/vulkan-wsi/patches

- [0001-link-x11-external-memory.patch](../dependencies/patches/native/tools/vulkan-wsi/patches/0001-link-x11-external-memory.patch) · link x11 external memory

## dependencies/patches/native/tools/xbox

- [droiddeck-cloud-token.patch](../dependencies/patches/native/tools/xbox/droiddeck-cloud-token.patch) · droiddeck cloud token
- [droiddeck-credential-diagnostics.patch](../dependencies/patches/native/tools/xbox/droiddeck-credential-diagnostics.patch) · droiddeck credential diagnostics
- [droiddeck-credential-fallback.patch](../dependencies/patches/native/tools/xbox/droiddeck-credential-fallback.patch) · droiddeck credential fallback
- [droiddeck-credentials.patch](../dependencies/patches/native/tools/xbox/droiddeck-credentials.patch) · droiddeck credentials
- [droiddeck-dlc-mount.patch](../dependencies/patches/native/tools/xbox/droiddeck-dlc-mount.patch) · droiddeck dlc mount
- [droiddeck-launch-view.patch](../dependencies/patches/native/tools/xbox/droiddeck-launch-view.patch) · droiddeck launch view
- [droiddeck-legacy-install.patch](../dependencies/patches/native/tools/xbox/droiddeck-legacy-install.patch) · droiddeck legacy install
- [droiddeck-legacy-packages.patch](../dependencies/patches/native/tools/xbox/droiddeck-legacy-packages.patch) · droiddeck legacy packages
- [droiddeck-legacy-run.patch](../dependencies/patches/native/tools/xbox/droiddeck-legacy-run.patch) · droiddeck legacy run
- [droiddeck-library-subscriptions.patch](../dependencies/patches/native/tools/xbox/droiddeck-library-subscriptions.patch) · droiddeck library subscriptions
- [droiddeck-licensing-device-ticket.patch](../dependencies/patches/native/tools/xbox/droiddeck-licensing-device-ticket.patch) · droiddeck licensing device ticket
- [droiddeck-msixvc2.patch](../dependencies/patches/native/tools/xbox/droiddeck-msixvc2.patch) · droiddeck msixvc2

## dependencies/runtime

- [nativeguest-ordinary-user.patch](../dependencies/runtime/nativeguest-ordinary-user.patch) · nativeguest ordinary user

## dependencies/xwayland/patches

- [0001-linear-dri3-prototype.patch](../dependencies/xwayland/patches/0001-linear-dri3-prototype.patch) · linear dri3 prototype
- [0002-benchmark-legacy-linear-opt-in.patch](../dependencies/xwayland/patches/0002-benchmark-legacy-linear-opt-in.patch) · benchmark legacy linear opt in
- [0003-advertise-dri3-linear-modifiers.patch](../dependencies/xwayland/patches/0003-advertise-dri3-linear-modifiers.patch) · advertise dri3 linear modifiers
- [0004-rootless-xdg-prototype.patch](../dependencies/xwayland/patches/0004-rootless-xdg-prototype.patch) · rootless xdg prototype
- [0005-rootless-toplevel-events.patch](../dependencies/xwayland/patches/0005-rootless-toplevel-events.patch) · rootless toplevel events
- [0006-asl-rootless-transient-surfaces.patch](../dependencies/xwayland/patches/0006-asl-rootless-transient-surfaces.patch) · asl rootless transient surfaces
- [0007-asl-x11-startup-dialog.patch](../dependencies/xwayland/patches/0007-asl-x11-startup-dialog.patch) · asl x11 startup dialog
- [0008-bind-dmabuf-for-linear-dri3.patch](../dependencies/xwayland/patches/0008-bind-dmabuf-for-linear-dri3.patch) · bind dmabuf for linear dri3
