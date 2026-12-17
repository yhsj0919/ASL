static jclass borrowed_encoder_class;

class BorrowedInput {
    JNIEnv *env{};
    bool attached{};
    jobject session{};
    jmethodID encode{},close{},close_buffer{};
    unsigned returned{}, staged{};
    int signal_[2]{-1,-1};
    struct Scratch {
        std::unique_ptr<AHardwareBuffer,decltype(&AHardwareBuffer_release)> buffer{nullptr,AHardwareBuffer_release};
    } scratch[2];
    GpuYuvTransfer transfer;
    PlaneCache planes{};
    bool failed() {
        if (!env->ExceptionCheck()) return false;
        env->ExceptionDescribe();
        env->ExceptionClear();
        return true;
    }
public:
    int completion_fd() const { return signal_[0]; }
    bool finish(uint32_t *bytes,bool *key) {
        pollfd wait{signal_[0],POLLIN,0};
        int result=0;
        if (poll(&wait,1,1500)<=0 || recv(signal_[0],&result,sizeof result,0)!=sizeof result ||
            !result || result==INT32_MIN) return false;
        *key=result>0;
        *bytes=std::abs(result);
        ++returned;
        return true;
    }
    bool open(const venc_config &c,const char *name,bool ten) {
        if (!borrowed_encoder_class || !encoder_vm) return false;
        if (encoder_vm->GetEnv(reinterpret_cast<void **>(&env),JNI_VERSION_1_6)!=JNI_OK) {
            if (encoder_vm->AttachCurrentThread(&env,nullptr)!=JNI_OK) return false;
            attached=true;
        }
        if (socketpair(AF_UNIX,SOCK_SEQPACKET|SOCK_CLOEXEC,0,signal_)<0) return false;
        auto cls=borrowed_encoder_class;
        auto ctor=env->GetMethodID(cls,"<init>","(Ljava/lang/String;IIIIFFZZI)V");
        if (failed() || !ctor) return false;
        encode=env->GetMethodID(cls,"encode","(Landroid/hardware/HardwareBuffer;JZLjava/nio/ByteBuffer;Z)V");
        if (failed() || !encode) return false;
        close=env->GetMethodID(cls,"close","()V");
        if (failed() || !close) return false;
        auto hw=env->FindClass("android/hardware/HardwareBuffer");
        if (failed() || !hw) return false;
        close_buffer=env->GetMethodID(hw,"close","()V");
        env->DeleteLocalRef(hw);
        if (failed() || !close_buffer) return false;
        auto component=env->NewStringUTF(name);
        if (failed() || !component) return false;
        float fps=float(c.fps_den)/c.fps_num;
        float interval=c.gop && c.gop<65535 ? std::max(0.1f,c.gop/fps) : 3600.f;
        bool hevc=c.codec==VENC_HEVC;
        session=env->NewObject(cls,ctor,component,c.width,c.height,hevc?(ten?2:1):avc_profile(c.profile),
            c.bitrate,fps,interval,(jboolean)hevc,(jboolean)c.vbr,signal_[1]);
        env->DeleteLocalRef(component);
        return !failed() && session;
    }
    // A copied decoder frame at a drain boundary has no AImage. Feed it
    // through a private linear buffer instead of changing codec mid-stream.
    AHardwareBuffer *stage(int fd,const venc_dmabuf &in,const venc_config &c,bool ten,unsigned slot) {
        auto &staging=scratch[slot].buffer;
        if (!staging) {
            AHardwareBuffer_Desc desc{};
            desc.width=c.width;
            desc.height=c.height;
            desc.layers=1;
            desc.format=ten?54:AHARDWAREBUFFER_FORMAT_Y8Cb8Cr8_420;
            desc.usage=AHARDWAREBUFFER_USAGE_VIDEO_ENCODE|AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN;
            AHardwareBuffer *buffer=nullptr;
            if (AHardwareBuffer_allocate(&desc,&buffer)!=0) return nullptr;
            staging.reset(buffer);
        }
        LinearYuvLayout layout{};
        int dst=linear_yuv_dmabuf(staging.get(),c.width,c.height,ten,layout,planes);
        if (dst<0 || !transfer.copy_linear(fd,dst,c.width*(ten?2:1),c.height,
                in.stride,in.uv_offset,layout.stride,layout.uv_offset)) return nullptr;
        ++staged;
        return staging.get();
    }
    bool write(AHardwareBuffer *buffer,const venc_frame &f,Mapping out) {
        auto hw=AHardwareBuffer_toHardwareBuffer(env,buffer);
        if (failed() || !hw) return false;
        auto target=env->NewDirectByteBuffer(out.data,out.size);
        bool error=failed() || !target;

        if (!error) {
            env->CallVoidMethod(session,encode,hw,(jlong)f.pts_us,(jboolean)f.keyframe,target,(jboolean)(f.input==0x54524345));
            error=failed();
        }
        if (target) env->DeleteLocalRef(target);
        env->CallVoidMethod(hw,close_buffer);
        error=failed() || error;
        env->DeleteLocalRef(hw);
        return !error;
    }
    ~BorrowedInput() {
        if (session) {
            env->CallVoidMethod(session,close);
            failed();
            env->DeleteLocalRef(session);
            LOG("VA AHB returned=%u staged=%u",returned,staged);
        }
        for (int fd:signal_) if (fd>=0) ::close(fd);
        if (attached) encoder_vm->DetachCurrentThread();
    }
};
