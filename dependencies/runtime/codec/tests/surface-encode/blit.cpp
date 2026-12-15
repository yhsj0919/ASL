// Standalone JNI probe. Reuse the exact mapper and Vulkan implementation from ASL.
#include <android/hardware_buffer_jni.h>
#include "../../venc_server.cpp"

static thread_local std::unique_ptr<GpuYuvTransfer> transfer;
static thread_local PlaneCache planes;

extern "C" JNIEXPORT jboolean JNICALL Java_SurfaceEncode_blit(
    JNIEnv *env, jclass, jobject src, jobject dst, jint width, jint height, jboolean ten) {
    if (!src) { transfer.reset(); planes={}; return true; }
    AHardwareBuffer *input=AHardwareBuffer_fromHardwareBuffer(env,src);
    AHardwareBuffer *output=AHardwareBuffer_fromHardwareBuffer(env,dst);
    if (!input || !output) return false;
    LinearYuvLayout layout{};
    int fd=linear_yuv_dmabuf(output,width,height,ten,layout,planes);
    if (!transfer) {
        AHardwareBuffer_Desc d{};
        AHardwareBuffer_describe(input,&d);
        fprintf(stderr,"input=%ux%u format=%u output fd=%d stride=%u uv=%u size=%u\n",
            d.width,d.height,d.format,fd,layout.stride,layout.uv_offset,layout.size);
        transfer=std::make_unique<GpuYuvTransfer>(ten);
    }
    if (fd<0 || !layout.stride || layout.uv_offset%layout.stride ||
        uint64_t(layout.uv_offset)*3/2>layout.size) return false;
    return transfer->write(input,fd,width,height,layout.stride,layout.uv_offset/layout.stride);
}
