#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>
#include <xf86drm.h>
int main(void) {
    drmDevicePtr devices[16];
    int count=drmGetDevices2(0,devices,16);
    printf("drmGetDevices2: %d (%s)\n",count,count<0?strerror(-count):"ok");
    for(int i=0;i<count;i++) {
        if(devices[i]->available_nodes & (1<<DRM_NODE_RENDER))
            printf("render node: %s\n",devices[i]->nodes[DRM_NODE_RENDER]);
    }
    if(count>0) drmFreeDevices(devices,count);
    const char *paths[]={"/dev/dri/renderD128","/dev/dri/card0","/dev/mali0"};
    for(unsigned i=0;i<sizeof(paths)/sizeof(*paths);i++) {
        int fd=open(paths[i],O_RDWR|O_CLOEXEC);
        if(fd<0) { printf("%s: open: %s\n",paths[i],strerror(errno)); continue; }
        drmVersionPtr ver=drmGetVersion(fd);
        if(ver) { printf("%s: DRM driver %s\n",paths[i],ver->name); drmFreeVersion(ver); }
        else printf("%s: DRM_IOCTL_VERSION: %s\n",paths[i],strerror(errno));
        close(fd);
    }
}
