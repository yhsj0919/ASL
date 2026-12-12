#define _GNU_SOURCE
#include <va/va.h>
#include <va/va_backend.h>
#include <va/va_drmcommon.h>
#include <assert.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <poll.h>
#include <linux/dma-buf.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <unistd.h>
#define CHECK(expr) do { VAStatus status=(expr); if(status) {fprintf(stderr,"%s: %s\n",#expr,vaErrorStr(status));return 1;} } while(0)
static unsigned prefix(const uint8_t *p, size_t n) {
    if (n<3 || p[0] || p[1]) return 0;
    if (p[2]==1) return 3;
    return n>=4 && p[2]==0 && p[3]==1 ? 4 : 0;
}
static int valid(VADisplayContextP ctx) { return ctx->pDriverContext!=NULL; }
static void destroy(VADisplayContextP ctx) { (void)ctx; }
static VAStatus names(VADisplayContextP ctx,char **out,unsigned *n) {
    (void)ctx;
    if (*n) { out[0]=strdup("asl"); *n=1; }
    return VA_STATUS_SUCCESS;
}
static uint64_t fingerprint(const VADRMPRIMESurfaceDescriptor *desc) {
    int fd=desc->objects[0].fd;
    size_t size=desc->objects[0].size;
    uint8_t *pixels=mmap(NULL,size,PROT_READ,MAP_SHARED,fd,0);
    assert(pixels!=MAP_FAILED);
    struct dma_buf_sync sync={DMA_BUF_SYNC_READ|DMA_BUF_SYNC_START};
    assert(ioctl(fd,DMA_BUF_IOCTL_SYNC,&sync)==0);
    uint64_t hash=14695981039346656037ULL;
    for(unsigned plane=0;plane<2;plane++)
        for(unsigned y=0;y<(plane?240:480);y++)
            for(unsigned x=0;x<854;x++)
                hash=(hash^pixels[desc->layers[plane].offset[0]+y*desc->layers[plane].pitch[0]+x])*1099511628211ULL;
    sync.flags=DMA_BUF_SYNC_READ|DMA_BUF_SYNC_END;
    assert(ioctl(fd,DMA_BUF_IOCTL_SYNC,&sync)==0);
    munmap(pixels,size);
    return hash;
}
/* Use the 854x480 Main fixture from the H.264 PRIME2 test. Each access unit
 * starts with a little-endian uint32 byte count and an int64 media PTS. */
int main(int argc, char **argv) {
    if (argc != 2) {
        fprintf(stderr, "Usage: %s FIXTURE\n", argv[0]);
        return 2;
    }
    int major,minor;
    struct VADriverContext backend={0};
    struct VADisplayContext display={.vadpy_magic=VA_DISPLAY_MAGIC,.pDriverContext=&backend,
        .vaIsValid=valid,.vaDestroy=destroy,.vaGetDriverNames=names};
    backend.pDisplayContext=&display;
    VADisplay va=&display;
    assert(va);
    CHECK(vaInitialize(va,&major,&minor));
    printf("%s\n",vaQueryVendorString(va));
    VAConfigID cfg; VAContextID ctx;
    VASurfaceID surfaces[24];
    CHECK(vaCreateConfig(va,VAProfileH264Main,VAEntrypointVLD,NULL,0,&cfg));
    CHECK(vaCreateSurfaces(va,VA_RT_FORMAT_YUV420,854,480,surfaces,24,NULL,0));
    CHECK(vaCreateContext(va,cfg,854,480,VA_PROGRESSIVE,surfaces,24,&ctx));
    FILE *sample=fopen(argv[1],"rb");
    assert(sample);
    int64_t pts[24];
    VADRMPRIMESurfaceDescriptor cached;
    CHECK(vaExportSurfaceHandle(va,surfaces[0],VA_SURFACE_ATTRIB_MEM_TYPE_DRM_PRIME_2,
                               VA_EXPORT_SURFACE_READ_ONLY|VA_EXPORT_SURFACE_SEPARATE_LAYERS,&cached));
    struct stat backing;
    assert(fstat(cached.objects[0].fd,&backing)==0);
    uint64_t previous=0;
    struct pollfd fence={.fd=-1,.events=POLLIN};
    for (unsigned i=0;i<24;i++) {
        uint32_t size;
        assert(fread(&size,4,1,sample)==1 && fread(&pts[i],8,1,sample)==1);
        uint8_t *bytes=malloc(size);
        assert(bytes && fread(bytes,1,size,sample)==size);
        VASurfaceID target=i==12 ? surfaces[0] : surfaces[i];
        if(i==12){
            CHECK(vaSyncSurface(va,target));
            previous=fingerprint(&cached);
        }
        CHECK(vaBeginPicture(va,ctx,target));
        VAPictureParameterBufferH264 p = {.num_ref_frames=2,.picture_width_in_mbs_minus1=53,
            .picture_height_in_mbs_minus1=29,.pic_init_qp_minus26=2,.seq_fields.bits.chroma_format_idc=1,
            .seq_fields.bits.log2_max_frame_num_minus4=1,.seq_fields.bits.log2_max_pic_order_cnt_lsb_minus4=3,
            .seq_fields.bits.frame_mbs_only_flag=1,.seq_fields.bits.direct_8x8_inference_flag=1,
            .pic_fields.bits.pic_order_present_flag=1,.pic_fields.bits.deblocking_filter_control_present_flag=1};
        VABufferID param;
        CHECK(vaCreateBuffer(va,ctx,VAPictureParameterBufferType,sizeof(p),1,&p,&param));
        CHECK(vaRenderPicture(va,ctx,&param,1));
        CHECK(vaDestroyBuffer(va,param));
        for (size_t pos=0; pos<size;) {
            unsigned lead=prefix(bytes+pos,size-pos);
            assert(lead);
            pos+=lead;
            size_t end=pos+1;
            while(end<size && !prefix(bytes+end,size-end)) end++;
            unsigned type=bytes[pos]&31;
            if (type==1 || type==5) {
                VASliceParameterBufferH264 slice={.slice_data_size=end-pos};
                VABufferID buf[2];
                CHECK(vaCreateBuffer(va,ctx,VASliceParameterBufferType,sizeof(slice),1,&slice,&buf[0]));
                CHECK(vaCreateBuffer(va,ctx,VASliceDataBufferType,end-pos,1,bytes+pos,&buf[1]));
                CHECK(vaRenderPicture(va,ctx,buf,2));
                CHECK(vaDestroyBuffer(va,buf[0]));
                CHECK(vaDestroyBuffer(va,buf[1]));
            }
            pos=end;
        }
        free(bytes);
        CHECK(vaEndPicture(va,ctx));
        if(i==12) {
            struct dma_buf_export_sync_file snapshot={.flags=DMA_BUF_SYNC_READ,.fd=-1};
            assert(ioctl(cached.objects[0].fd,DMA_BUF_IOCTL_EXPORT_SYNC_FILE,&snapshot)==0);
            fence.fd=snapshot.fd;
            assert(poll(&fence,1,0)==0);
        }
    }
    CHECK(vaSyncSurface(va,surfaces[0]));
    assert(poll(&fence,1,1000)==1 && (fence.revents & POLLIN));
    close(fence.fd);
    const uint64_t synchronized=fingerprint(&cached);
    assert(synchronized!=previous);
    printf("inode=%llu previous_PTS=%lld new_PTS=%lld previous=%016llx ready=%016llx\n",
           (unsigned long long)backing.st_ino,(long long)pts[0],(long long)pts[12],
           (unsigned long long)previous,(unsigned long long)synchronized);
    close(cached.objects[0].fd);
    fclose(sample);
    CHECK(vaDestroyContext(va,ctx));
    CHECK(vaDestroySurfaces(va,surfaces,24));
    CHECK(vaDestroyConfig(va,cfg));
    CHECK(vaTerminate(va));
}