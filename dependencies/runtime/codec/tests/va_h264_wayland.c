#define _GNU_SOURCE
#include <va/va.h>
#include <va/va_wayland.h>
#include <va/va_drmcommon.h>
#include <assert.h>
#include <fcntl.h>
#include <linux/dma-buf.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#define CHECK(expr) do { VAStatus status=(expr); if(status) {fprintf(stderr,"%s: %s\n",#expr,vaErrorStr(status));return 1;} } while(0)
static unsigned prefix(const uint8_t *p, size_t n) {
    if (n<3 || p[0] || p[1]) return 0;
    if (p[2]==1) return 3;
    return n>=4 && p[2]==0 && p[3]==1 ? 4 : 0;
}
int main(void) {
    int fd,major,minor; struct wl_display *wl=wl_display_connect(NULL); assert(wl);
    VADisplay va=vaGetDisplayWl(wl);
    assert(va);
    CHECK(vaInitialize(va,&major,&minor));
    printf("%s\n",vaQueryVendorString(va));
    VAConfigID cfg; VAContextID ctx;
    VASurfaceID surfaces[12];
    CHECK(vaCreateConfig(va,VAProfileH264Main,VAEntrypointVLD,NULL,0,&cfg));
    CHECK(vaCreateSurfaces(va,VA_RT_FORMAT_YUV420,854,480,surfaces,12,NULL,0));
    VADRMPRIMESurfaceDescriptor before;
    CHECK(vaSyncSurface(va,surfaces[0]));
    CHECK(vaExportSurfaceHandle(va,surfaces[0],VA_SURFACE_ATTRIB_MEM_TYPE_DRM_PRIME_2,
                               VA_EXPORT_SURFACE_READ_ONLY|VA_EXPORT_SURFACE_SEPARATE_LAYERS,&before));
    CHECK(vaCreateContext(va,cfg,854,480,VA_PROGRESSIVE,surfaces,12,&ctx));
    FILE *sample=fopen("/data/local/tmp/asl-rc6-video-sample.bin","rb");
    assert(sample);
    int64_t pts[12];
    for (unsigned i=0;i<12;i++) {
        uint32_t size;
        assert(fread(&size,4,1,sample)==1 && fread(&pts[i],8,1,sample)==1);
        uint8_t *bytes=malloc(size);
        assert(bytes && fread(bytes,1,size,sample)==size);
        CHECK(vaBeginPicture(va,ctx,surfaces[i]));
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
    }
    for (unsigned i=0;i<8;i++) {
        CHECK(vaSyncSurface(va,surfaces[i]));
        VADRMPRIMESurfaceDescriptor d;
        CHECK(vaExportSurfaceHandle(va,surfaces[i],VA_SURFACE_ATTRIB_MEM_TYPE_DRM_PRIME_2,
                                    VA_EXPORT_SURFACE_READ_ONLY|VA_EXPORT_SURFACE_SEPARATE_LAYERS,&d));
        assert(d.num_objects==1 && d.num_layers==2 && d.width==854 && d.height==480);
        fd=d.objects[0].fd;
        if (i==0) {
            struct stat original, decoded;
            assert(fstat(before.objects[0].fd,&original)==0 && fstat(fd,&decoded)==0);
            assert(original.st_dev==decoded.st_dev && original.st_ino==decoded.st_ino);
            close(before.objects[0].fd);
        }
        uint8_t *map=mmap(NULL,d.objects[0].size,PROT_READ,MAP_SHARED,fd,0);
        assert(map!=MAP_FAILED);
        struct dma_buf_sync sync={DMA_BUF_SYNC_READ|DMA_BUF_SYNC_START};
        assert(ioctl(fd,DMA_BUF_IOCTL_SYNC,&sync)==0);
        char path[64];
        snprintf(path,sizeof(path),"va-%lld.nv12",(long long)pts[i]);
        FILE *out=fopen(path,"wb");
        assert(out);
        for (unsigned layer=0;layer<2;layer++)
            for (unsigned row=0;row<(layer?240:480);row++)
                assert(fwrite(map+d.layers[layer].offset[0]+row*d.layers[layer].pitch[0],1,854,out)==854);
        fclose(out);
        sync.flags=DMA_BUF_SYNC_READ|DMA_BUF_SYNC_END;
        assert(ioctl(fd,DMA_BUF_IOCTL_SYNC,&sync)==0);
        munmap(map,d.objects[0].size);
        close(fd);
    }
    /* Recycle a completed surface while other frames still belong to the context. */
    CHECK(vaDestroySurfaces(va,surfaces,1));
    CHECK(vaCreateSurfaces(va,VA_RT_FORMAT_YUV420,854,480,surfaces,1,NULL,0));
    CHECK(vaSyncSurface(va,surfaces[0]));
    fclose(sample);
    CHECK(vaDestroyContext(va,ctx));
    CHECK(vaDestroySurfaces(va,surfaces,12));
    CHECK(vaDestroyConfig(va,cfg));
    CHECK(vaTerminate(va)); wl_display_disconnect(wl); puts("VA PRIME2 PASS");
}
