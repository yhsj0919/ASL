#include <android/hardware_buffer_jni.h>
#include <android/hardware_buffer.h>
#include <linux/dma-buf.h>
#include <sys/ioctl.h>
#include <fcntl.h>
#include <linux/dma-heap.h>
#include <unistd.h>
#include <sys/stat.h>
#include <time.h>
#include <errno.h>
#include <dlfcn.h>
typedef struct { int version,numFds,numInts,data[]; } native_handle_t;
static jlong now(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC,&t);
    return (jlong)t.tv_sec*1000000000+t.tv_nsec;
}
static int image_fd(JNIEnv *env, jobject obj) {
    AHardwareBuffer *b=AHardwareBuffer_fromHardwareBuffer(env,obj);
    const native_handle_t *(*get)(AHardwareBuffer *)=dlsym(RTLD_DEFAULT,"AHardwareBuffer_getNativeHandle");
    if(!get || !b)return -ENOSYS;
    const native_handle_t *h=get(b);
    if(!h)return -EINVAL;
    AHardwareBuffer_Desc desc;
    AHardwareBuffer_describe(b, &desc);
    int fd=-1;
    for(int i=0;i<h->numFds;i++){
        struct stat st;
        if(!fstat(h->data[i],&st) && st.st_size>=(int64_t)desc.width*desc.height*3/2){
            if(fd>=0)return -EINVAL;
            fd=h->data[i];
        }
    }
    if(fd<0)return -EBADF;
    return fd;
}

JNIEXPORT jint JNICALL Java_BorrowEncode_imageFd(JNIEnv *env,jclass cls,jobject obj) {
    return image_fd(env,obj);
}

JNIEXPORT jlong JNICALL Java_BorrowEncode_readSyncNs(JNIEnv *env,jclass cls,jobject obj) {
    int fd=image_fd(env,obj);
    if(fd<0)return fd;
    jlong start=now();
    for(int end=0;end<2;end++){
        struct dma_buf_sync s={.flags=DMA_BUF_SYNC_READ|(end?DMA_BUF_SYNC_END:DMA_BUF_SYNC_START)};
        while(ioctl(fd,DMA_BUF_IOCTL_SYNC,&s)<0){
            if(errno!=EINTR && errno!=EAGAIN)return -errno;
        }
    }
    return now()-start;
}

#include <sys/mman.h>

// Only build and remove the CPU mapping. Never access the image payload.
JNIEXPORT jlong JNICALL Java_BorrowEncode_mapNs(JNIEnv *env,jclass cls,jobject obj) {
    int fd=image_fd(env,obj);
    if(fd<0)return fd;
    struct stat st;
    if(fstat(fd,&st)<0)return -errno;
    jlong start=now();
    void *address=mmap(NULL,st.st_size,PROT_READ,MAP_SHARED,fd,0);
    if(address==MAP_FAILED)return -errno;
    jlong elapsed=now()-start;
    if(munmap(address,st.st_size)<0)return -errno;
    return elapsed;
}

JNIEXPORT jint JNICALL Java_BorrowEncode_linuxHeap(JNIEnv *env,jclass cls){
    int heap=open("/dev/dma_heap/system",O_RDONLY|O_CLOEXEC);
    if(heap<0)return -errno;
    struct dma_heap_allocation_data d={.len=3840u*2160*3/2,.fd_flags=O_RDWR|O_CLOEXEC};
    int status=ioctl(heap,DMA_HEAP_IOCTL_ALLOC,&d)==0?(int)d.fd:-errno;
    close(heap);return status;
}

#include <android/native_window_jni.h>
#include <stdio.h>

JNIEXPORT void JNICALL Java_BorrowEncode_preallocate(JNIEnv *env,jclass cls,jobject surface) {
    ANativeWindow *window=ANativeWindow_fromSurface(env,surface);
    if (!window) {
        (*env)->ThrowNew(env,(*env)->FindClass(env,"java/lang/IllegalStateException"),"missing decoder window");
        return;
    }
    jlong start=now();
    ANativeWindow_tryAllocateBuffers(window);
    jlong us=(now()-start)/1000;
    printf("allocation hint %dx%d format=%d elapsed=%lld us\n",ANativeWindow_getWidth(window),
           ANativeWindow_getHeight(window),ANativeWindow_getFormat(window),(long long)us);
    fflush(stdout);
    ANativeWindow_release(window);
}

JNIEXPORT jlong JNICALL Java_DecoderPool_pageNs(JNIEnv *env, jclass cls, jobject obj, jboolean tail) {
    int fd = image_fd(env, obj);
    struct stat st;
    long page = sysconf(_SC_PAGESIZE);
    if (fd < 0 || page <= 0 || fstat(fd, &st) || st.st_size < page) return -1;
    off_t offset = tail ? (st.st_size/page - 1)*page : 0;
    struct timespec a, b;
    clock_gettime(CLOCK_THREAD_CPUTIME_ID, &a);
    void *p = mmap(NULL, page, PROT_READ, MAP_SHARED, fd, offset);
    clock_gettime(CLOCK_THREAD_CPUTIME_ID, &b);
    if (p == MAP_FAILED || munmap(p, page)) return -1;
    return (b.tv_sec - a.tv_sec)*1000000000LL + b.tv_nsec - a.tv_nsec;
}
