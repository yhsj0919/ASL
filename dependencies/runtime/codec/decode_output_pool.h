// Owned by the decoder thread, including all JNI references.
static JavaVM *pool_vm;
static jclass pool_class;
struct PoolReader {
    JNIEnv *env=nullptr;
    bool attached=false;
    jobject reader=nullptr;
    ANativeWindow *window=nullptr;
    jmethodID acquire, release, close;
    jfieldID buffer;
    unsigned moved=0, next=0, count=0, streak=0;
    std::map<uint64_t,bool> costs;

    bool error() {
        if (!env->ExceptionCheck()) return false;
        env->ExceptionDescribe();
        env->ExceptionClear();
        return true;
    }

    bool open(int w,int h,int slots) {
        if (!pool_class || !pool_vm) return false;
        if (pool_vm->GetEnv((void**)&env,JNI_VERSION_1_6)!=JNI_OK) {
            if(pool_vm->AttachCurrentThread(&env,nullptr)!=JNI_OK) return false;
            attached=true;
        }
        auto init=env->GetMethodID(pool_class,"<init>","(III)V");
        auto surface=env->GetMethodID(pool_class,"surface","()Landroid/view/Surface;");
        acquire=env->GetMethodID(pool_class,"acquire","(J)Ldev/asl/codec/PoolReader$Frame;");
        release=env->GetMethodID(pool_class,"release","(Ldev/asl/codec/PoolReader$Frame;Z)V");
        close=env->GetMethodID(pool_class,"close","()V");
        if(error()) return false;
        reader=env->NewObject(pool_class,init,w,h,slots);
        if(error() || !reader) return false;
        auto s=env->CallObjectMethod(reader,surface);
        if(error() || !s) return false;
        window=ANativeWindow_fromSurface(env,s);
        env->DeleteLocalRef(s);
        buffer=nullptr;
        return window!=nullptr;
    }

    jobject get(int64_t pts,AHardwareBuffer **out) {
        for(int i=0;i<100;i++) {
            auto f=env->CallObjectMethod(reader,acquire,(jlong)pts);
            if(error()) return nullptr;
            if(!f) {usleep(200);continue;}
            if(!buffer) {
                auto cls=env->GetObjectClass(f);
                buffer=env->GetFieldID(cls,"buffer","Landroid/hardware/HardwareBuffer;");
                env->DeleteLocalRef(cls);
            }
            auto b=env->GetObjectField(f,buffer);
            if(b) {
                *out=AHardwareBuffer_fromHardwareBuffer(env,b);
                env->DeleteLocalRef(b);
            }
            return f;
        }
        return nullptr;
    }

    // Compare equal-size mappings to estimate scatter-list traversal cost.
    // Never access pixels or keep a mapping after sampling.
    static bool expensive(int fd) {
        struct stat st;
        long size=sysconf(_SC_PAGESIZE);
        if(size<1 || fstat(fd,&st) || st.st_size<size) return false;
        int64_t samples[2][7];
        for(int i=0;i<7;i++) for(int j=0;j<2;j++) {
            struct timespec a,b;
            clock_gettime(CLOCK_THREAD_CPUTIME_ID,&a);
            auto p=mmap(nullptr,size,PROT_READ,MAP_SHARED,fd,j*(st.st_size/size-1)*size);
            clock_gettime(CLOCK_THREAD_CPUTIME_ID,&b);
            if(p==MAP_FAILED || munmap(p,size)) return false;
            samples[j][i]=(b.tv_sec-a.tv_sec)*1000000000LL+b.tv_nsec-a.tv_nsec;
        }
        for(auto &s:samples) std::sort(s,s+7);
        return samples[0][3]>0 && samples[1][3]>=2*samples[0][3];
    }

    void put(jobject frame,int fd) {
        bool retire=false;
        if(fd>=0 && moved<144 && costs.size()<256) {
            ++count;
            struct stat st;
            if(!fstat(fd,&st) && st.st_ino) {
                auto entry=costs.emplace(st.st_ino,false);
                if(entry.second) entry.first->second=expensive(fd);
                if(entry.second && !entry.first->second) streak=0;
                if(entry.first->second && count>=next) {
                    retire=true;
                    ++moved;
                    ++streak;
                    // Back off when replacement buffers remain expensive.
                    next=count+(streak<5 ? 1 : streak<12 ? 12 : streak<24 ? 48 : 96);
                }
            }
        }
        env->CallVoidMethod(reader,release,frame,(jboolean)retire);
        error();
        env->DeleteLocalRef(frame);
    }
    void reset() {
        if(window) ANativeWindow_release(window);
        if(reader) {
            env->CallVoidMethod(reader,close);
            error();
            env->DeleteLocalRef(reader);
        }
        if(attached) pool_vm->DetachCurrentThread();
        *this=PoolReader{};
    }
};
