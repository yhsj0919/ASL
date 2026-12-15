// The class is resolved from the app class loader on nativeStart, not on a binder thread.
static JavaVM *encoder_vm;
static jclass encoder_class;

class EncoderInput {
    JNIEnv *env{};
    bool attached{};
    jobject writer{};
    jmethodID acquire{}, submit{}, close{}, close_buffer{};
    GpuYuvTransfer gpu;
    PlaneCache cache{};
    bool exception() {
        if (!env->ExceptionCheck()) return false;
        env->ExceptionDescribe();
        env->ExceptionClear();
        return true;
    }
public:
    bool open(AMediaCodec *codec, const venc_config &c, bool ten) {
        if (!encoder_class || !gpu.available()) return false;
        if (encoder_vm->GetEnv(reinterpret_cast<void **>(&env),JNI_VERSION_1_6)!=JNI_OK) {
            if (encoder_vm->AttachCurrentThread(&env,nullptr)!=JNI_OK) return false;
            attached=true;
        }
        auto ctor=env->GetMethodID(encoder_class,"<init>","(Landroid/view/Surface;IIZ)V");
        if (exception() || !ctor) return false;
        acquire=env->GetMethodID(encoder_class,"acquire","()Landroid/hardware/HardwareBuffer;");
        if (exception() || !acquire) return false;
        submit=env->GetMethodID(encoder_class,"submit","(J)V");
        if (exception() || !submit) return false;
        close=env->GetMethodID(encoder_class,"close","()V");
        if (exception() || !close) return false;
        auto cls=env->FindClass("android/hardware/HardwareBuffer");
        if (exception() || !cls) return false;
        close_buffer=env->GetMethodID(cls,"close","()V");
        env->DeleteLocalRef(cls);
        if (exception() || !close_buffer) return false;
        ANativeWindow *window=nullptr;
        if (AMediaCodec_createInputSurface(codec,&window)!=AMEDIA_OK || !window) return false;
        auto surface=ANativeWindow_toSurface(env,window);
        ANativeWindow_release(window);
        if (exception() || !surface) return false;
        writer=env->NewObject(encoder_class,ctor,surface,c.width,c.height,(jboolean)ten);
        bool error=exception();
        env->DeleteLocalRef(surface);
        return !error && writer;
    }
    bool write(int fd, const venc_dmabuf &in, const venc_config &c, bool ten) {
        // The source can have an implicit producer fence even when VA has
        // finished submitting it. Wait before Vulkan takes foreign ownership.
        pollfd pending{fd,POLLIN,0};
        int ready;
        do { ready=poll(&pending,1,1000); } while (ready<0 && errno==EINTR);
        if (ready<=0 || !(pending.revents&POLLIN)) return false;
        jobject buffer=env->CallObjectMethod(writer,acquire);
        if (exception() || !buffer) return false;
        auto *ahb=AHardwareBuffer_fromHardwareBuffer(env,buffer);
        LinearYuvLayout layout{};
        int dst=ahb ? linear_yuv_dmabuf(ahb,c.width,c.height,ten,layout,cache) : -1;
        bool ok=dst>=0 && gpu.copy_linear(fd,dst,c.width*(ten?2:1),c.height,
            in.stride,in.uv_offset,layout.stride,layout.uv_offset);
        env->CallVoidMethod(buffer,close_buffer);
        env->DeleteLocalRef(buffer);
        if (exception() || !ok) return false;
        env->CallVoidMethod(writer,submit,(jlong)in.frame.pts_us);
        return !exception();
    }
    ~EncoderInput() {
        if (writer) {
            env->CallVoidMethod(writer,close);
            exception();
            env->DeleteLocalRef(writer);
        }
        if (attached) encoder_vm->DetachCurrentThread();
    }
};
