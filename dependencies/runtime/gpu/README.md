# Mali G2 PanVK

[build-g2-panvk.sh](build-g2-panvk.sh) builds the ARM64 Linux Vulkan ICD from the two SHA-256-verified source archives next to it. Run it with the output directory as the only argument in an ARM64 Ubuntu build environment with Clang, LLVM 21, CMake, Meson, Ninja, the Mesa shader compiler dependencies, and the X11 and Wayland development headers. Set ASL_GPU_BUILD_JOBS to change the number of Ninja workers.

The source archives contain the [G2 PanVK driver at 6c81aa8](https://github.com/freefrank/mali-g2-panvk/tree/6c81aa8c8fc631467591caa1a2d6467f1acb86a2) and the platform sources required for WSI from [Mesa at cad5ef5](https://github.com/chaotic-cx/mesa-mirror/tree/cad5ef5553b83009f6e5c805011b653bd72a46db). The transform feedback patch adapts [JimVulkan/mali-panvk at 6dc24ce](https://github.com/JimVulkan/mali-panvk/commit/6dc24ce). Source and patches retain their upstream copyright and SPDX notices.

The APK stages the built ICD into the Ubuntu root on desktop launch. An existing installation refreshes the staged driver when launching a new desktop session after an APK update. The application session checks for the G2-Ultra-NX MC16 renderer before using the driver. ASL does not change the system Vulkan loader configuration.

See the [graphics validation log](../../../docs/graphics-validation.md) for hardware results.
