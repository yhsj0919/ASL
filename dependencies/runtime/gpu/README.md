# Mali G2 PanVK

[build-g2-panvk.sh](build-g2-panvk.sh) builds the ARM64 Linux Vulkan ICD from the two SHA-256-verified source archives next to it. Run it with the output directory as the only argument in an ARM64 Ubuntu build environment with Clang, LLVM 21, CMake, Meson, Ninja, the Mesa shader compiler dependencies, and the X11 and Wayland development headers. Set ASL_GPU_BUILD_JOBS to change the number of Ninja workers.

The source archives contain the [G2 PanVK driver at 3c468a7 (exp209)](https://github.com/freefrank/mali-g2-panvk/tree/3c468a741b334f671c2d8679a2db3a1264c0c4ab) and the platform sources required for WSI from [Mesa at cad5ef5](https://github.com/chaotic-cx/mesa-mirror/tree/cad5ef5553b83009f6e5c805011b653bd72a46db). The transform feedback patch adapts [JimVulkan/mali-panvk at 6dc24ce](https://github.com/JimVulkan/mali-panvk/commit/6dc24ce). Source and patches retain their upstream copyright and SPDX notices.

The APK stages the built ICD into the Ubuntu root on desktop launch. An existing installation refreshes the staged driver when launching a new desktop session after an APK update. The application session checks for the G2-Ultra-NX MC16 renderer before using the driver. ASL does not change the system Vulkan loader configuration.

See the [graphics validation log](../../../docs/graphics-validation.md) for hardware results.

### Graphics API regression checks

The G2 build requires shared XCB, XCB DRI3 and X11-XCB libraries and readelf. It removes the staging RPATH with patchelf or CMake. The [IDVS patch](diagnostics/panvk-g2-idvs-global-writes.patch) follows the global-write restriction in [Manet c6ffbdc5](https://github.com/DsoTsin/mesa-manet/blob/c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca/src/panfrost/vulkan/csf/panvk_vX_cmd_draw.c#L4931-L4950) and uses the active hardware shader variant after the XFB patch.

From the GPU source directory inside an ASL graphical session, use the matching ICD. The probes need GCC, glslangValidator, Vulkan headers including VK_EXT_descriptor_heap, X11 and GL development files, and Zink. They create temporary files and a small GLX window.

```bash
VK_DRIVER_FILES="$ASL_PANVK_G2_ICD" bash diagnostics/check-graphics-api.sh g2
VK_DRIVER_FILES="$ASL_MANET_ICD" bash diagnostics/check-graphics-api.sh manet
```

The Vulkan test uses family 0 on this tablet. The heap probe uses the G2 layout with 32-byte storage descriptors and no reserved range. Do not infer support on other devices from these results.

### G2 and Manet API cross-check

Run `bash build-manet.sh /path/to/mesa-manet /path/to/output` with the pinned [Manet revision](https://github.com/DsoTsin/mesa-manet/tree/c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca) available in the checkout, LLVM 21, Rust 1.93, bindgen and Mesa dependencies. Meson uses its Rust wraps from subprojects/packagecache when populated. The isolated build used the upstream tarball with the same options and local wraps. The kbase guard remains for untested architectures. On v15 the final MSRTSS patch allocates per sample count on first use.

[Shader objects and pipeline rate](diagnostics/panvk-g2-shader-rate.patch) use Mesa vk_shader and the V15 primitive flags encoding from Manet [draw](https://github.com/DsoTsin/mesa-manet/blob/c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca/src/panfrost/vulkan/csf/panvk_vX_cmd_draw.c) and [Bifrost](https://github.com/DsoTsin/mesa-manet/blob/c6ffbdc5ea4685203e89d648e71cc6c7ecfc44ca/src/panfrost/compiler/bifrost/bifrost_compile.c) (MIT, Copyright 2020, 2026 Collabora Ltd., 2022 Alyssa Rosenzweig, 2025 Arm Ltd.). [Manet robustness and queries](diagnostics/manet-g2-robust-query.patch) reuse the image intrinsic filter from the JimVulkan transform feedback integration above (Mesa MIT), retaining Manet's texture fetch lowering. Run both suites above after changing either ICD.

[Manet descriptor heaps](diagnostics/manet-descriptor-heap.patch) adapt the heap lowering, sampler and resource table code from the JimVulkan patch above (Mesa MIT, 6dc24ce), adding Manet acceleration structure descriptors and its stage-aware push constants. The MSRTSS patches use the pinned drivers' image and view code (Mesa MIT). The G2 indirect statistics kernels run only within an active statistics query. See docs/graphics-validation.md for tested limits.
