#include <vulkan/vulkan.h>
#include <poll.h>
#include <fcntl.h>
#include <sys/ioctl.h>
#include <linux/dma-heap.h>
#include <linux/dma-buf.h>
#include <stdio.h>
#include <unistd.h>
#define VK_OK(call) do { VkResult result=(call); if(result!=VK_SUCCESS) { fprintf(stderr,"%s: %d\n",#call,result); return 1; } } while(0)
static int write_buffer(VkPhysicalDevice physical, const VkDeviceQueueCreateInfo *queue_info, int fd) {
    const char *extensions[]={VK_KHR_EXTERNAL_MEMORY_FD_EXTENSION_NAME,VK_EXT_EXTERNAL_MEMORY_DMA_BUF_EXTENSION_NAME};
    VkDeviceCreateInfo info={.sType=VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO,.queueCreateInfoCount=1,.pQueueCreateInfos=queue_info,.enabledExtensionCount=2,.ppEnabledExtensionNames=extensions};
    VkDevice device;
    VK_OK(vkCreateDevice(physical,&info,NULL,&device));
    VkQueue queue;
    vkGetDeviceQueue(device,0,0,&queue);
    const VkExternalMemoryHandleTypeFlagBits dma=VK_EXTERNAL_MEMORY_HANDLE_TYPE_DMA_BUF_BIT_EXT;
    VkExternalMemoryBufferCreateInfo external={.sType=VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_BUFFER_CREATE_INFO,.handleTypes=dma};
    VkBufferCreateInfo buffer_info={.sType=VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO,.pNext=&external,.size=4096,.usage=VK_BUFFER_USAGE_TRANSFER_DST_BIT,.sharingMode=VK_SHARING_MODE_EXCLUSIVE};
    VkBuffer buffer;
    VK_OK(vkCreateBuffer(device,&buffer_info,NULL,&buffer));
    VkMemoryRequirements requirement;
    vkGetBufferMemoryRequirements(device,buffer,&requirement);
    PFN_vkGetMemoryFdPropertiesKHR fd_props=(PFN_vkGetMemoryFdPropertiesKHR)vkGetDeviceProcAddr(device,"vkGetMemoryFdPropertiesKHR");
    VkMemoryFdPropertiesKHR properties={.sType=VK_STRUCTURE_TYPE_MEMORY_FD_PROPERTIES_KHR};
    VK_OK(fd_props(device,dma,fd,&properties));
    uint32_t allowed=requirement.memoryTypeBits&properties.memoryTypeBits;
    if(!allowed || requirement.size>4096) return 3;
    VkMemoryDedicatedAllocateInfo dedicated={.sType=VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO,.buffer=buffer};
    VkImportMemoryFdInfoKHR import={.sType=VK_STRUCTURE_TYPE_IMPORT_MEMORY_FD_INFO_KHR,.pNext=&dedicated,.handleType=dma,.fd=dup(fd)};
    VkMemoryAllocateInfo alloc={.sType=VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,.pNext=&import,.allocationSize=requirement.size,.memoryTypeIndex=__builtin_ctz(allowed)};
    VkDeviceMemory memory;
    VK_OK(vkAllocateMemory(device,&alloc,NULL,&memory));
    VK_OK(vkBindBufferMemory(device,buffer,memory,0));
    VkCommandPoolCreateInfo pool_info={.sType=VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO,.queueFamilyIndex=0};
    VkCommandPool pool;
    VK_OK(vkCreateCommandPool(device,&pool_info,NULL,&pool));
    VkCommandBufferAllocateInfo cmd_info={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,.commandPool=pool,.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY,.commandBufferCount=1};
    VkCommandBuffer cmd;
    VK_OK(vkAllocateCommandBuffers(device,&cmd_info,&cmd));
    VkCommandBufferBeginInfo begin={.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    VK_OK(vkBeginCommandBuffer(cmd,&begin));
    vkCmdFillBuffer(cmd,buffer,0,VK_WHOLE_SIZE,0x12345678);
    VK_OK(vkEndCommandBuffer(cmd));
    VkFenceCreateInfo fence_info={.sType=VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    VkFence fence;
    VK_OK(vkCreateFence(device,&fence_info,NULL,&fence));
    VkSubmitInfo submit={.sType=VK_STRUCTURE_TYPE_SUBMIT_INFO,.commandBufferCount=1,.pCommandBuffers=&cmd};
    VK_OK(vkQueueSubmit(queue,1,&submit,fence));
    VkResult result=vkWaitForFences(device,1,&fence,VK_TRUE,500000000);
    printf("writer fence=%d\n",result);
    fflush(stdout);
    // If blocked, the calling probe signals the external gate before process exit.
    if(result!=VK_SUCCESS) return 2;
    vkDestroyFence(device,fence,NULL);
    vkDestroyCommandPool(device,pool,NULL);
    vkDestroyBuffer(device,buffer,NULL);
    vkFreeMemory(device,memory,NULL);
    vkDestroyDevice(device,NULL);
    return 0;
}
int main(void) {
    VkApplicationInfo app={.sType=VK_STRUCTURE_TYPE_APPLICATION_INFO,.apiVersion=VK_API_VERSION_1_2};
    VkInstanceCreateInfo instance_info={.sType=VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO,.pApplicationInfo=&app};
    VkInstance instance;
    VK_OK(vkCreateInstance(&instance_info,NULL,&instance));
    VkPhysicalDevice devices[8]; uint32_t count=8;
    VK_OK(vkEnumeratePhysicalDevices(instance,&count,devices));
    if(!count) return 2;
    VkPhysicalDevice physical=devices[0];
    VkPhysicalDeviceProperties properties;
    vkGetPhysicalDeviceProperties(physical,&properties);
    VkPhysicalDeviceTimelineSemaphoreFeatures timeline_features={.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_TIMELINE_SEMAPHORE_FEATURES};
    VkPhysicalDeviceFeatures2 features={.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2,.pNext=&timeline_features};
    vkGetPhysicalDeviceFeatures2(physical,&features);
    VkPhysicalDeviceExternalFenceInfo fence_query={.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_EXTERNAL_FENCE_INFO,.handleType=VK_EXTERNAL_FENCE_HANDLE_TYPE_SYNC_FD_BIT};
    VkExternalFenceProperties fence_support={.sType=VK_STRUCTURE_TYPE_EXTERNAL_FENCE_PROPERTIES};
    vkGetPhysicalDeviceExternalFenceProperties(physical,&fence_query,&fence_support);
    printf("device=%s timeline=%u fence_features=%x\n",properties.deviceName,timeline_features.timelineSemaphore,fence_support.externalFenceFeatures);
    fflush(stdout);
    if(!timeline_features.timelineSemaphore || !(fence_support.externalFenceFeatures&VK_EXTERNAL_FENCE_FEATURE_EXPORTABLE_BIT)) return 3;
    float priority=1;
    VkDeviceQueueCreateInfo qi={.sType=VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO,.queueFamilyIndex=0,.queueCount=1,.pQueuePriorities=&priority};
    const char *extension=VK_KHR_EXTERNAL_FENCE_FD_EXTENSION_NAME;
    VkDeviceCreateInfo di={.sType=VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO,.pNext=&timeline_features,.queueCreateInfoCount=1,.pQueueCreateInfos=&qi,.enabledExtensionCount=1,.ppEnabledExtensionNames=&extension};
    VkDevice device;
    VK_OK(vkCreateDevice(physical,&di,NULL,&device));
    VkQueue queue;
    vkGetDeviceQueue(device,0,0,&queue);
    VkSemaphoreTypeCreateInfo type={.sType=VK_STRUCTURE_TYPE_SEMAPHORE_TYPE_CREATE_INFO,.semaphoreType=VK_SEMAPHORE_TYPE_TIMELINE};
    VkSemaphoreCreateInfo semaphore_info={.sType=VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO,.pNext=&type};
    VkSemaphore gate;
    VK_OK(vkCreateSemaphore(device,&semaphore_info,NULL,&gate));
    VkExportFenceCreateInfo export_info={.sType=VK_STRUCTURE_TYPE_EXPORT_FENCE_CREATE_INFO,.handleTypes=VK_EXTERNAL_FENCE_HANDLE_TYPE_SYNC_FD_BIT};
    VkFenceCreateInfo fence_info={.sType=VK_STRUCTURE_TYPE_FENCE_CREATE_INFO,.pNext=&export_info};
    VkFence fence;
    VK_OK(vkCreateFence(device,&fence_info,NULL,&fence));
    uint64_t value=1;
    VkTimelineSemaphoreSubmitInfo wait={.sType=VK_STRUCTURE_TYPE_TIMELINE_SEMAPHORE_SUBMIT_INFO,.waitSemaphoreValueCount=1,.pWaitSemaphoreValues=&value};
    VkPipelineStageFlags stage=VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
    VkSubmitInfo submit={.sType=VK_STRUCTURE_TYPE_SUBMIT_INFO,.pNext=&wait,.waitSemaphoreCount=1,.pWaitSemaphores=&gate,.pWaitDstStageMask=&stage};
    VK_OK(vkQueueSubmit(queue,1,&submit,fence));
    PFN_vkGetFenceFdKHR get_fd=(PFN_vkGetFenceFdKHR)vkGetDeviceProcAddr(device,"vkGetFenceFdKHR");
    VkFenceGetFdInfoKHR get_info={.sType=VK_STRUCTURE_TYPE_FENCE_GET_FD_INFO_KHR,.fence=fence,.handleType=VK_EXTERNAL_FENCE_HANDLE_TYPE_SYNC_FD_BIT};
    int fd=-1;
    VkResult result=get_fd(device,&get_info,&fd);
    printf("export=%d fd=%d\n",result,fd);
    struct pollfd wait_fd={.fd=fd,.events=POLLIN};
    int before=poll(&wait_fd,1,0);
    int writer_result=-1;
    int reader_before=-1;
    int reader_fd=-1;
    int heap=open("/dev/dma_heap/system",O_RDONLY|O_CLOEXEC);
    struct dma_heap_allocation_data buf={.len=4096,.fd_flags=O_RDWR|O_CLOEXEC};
    if(heap<0 || ioctl(heap,DMA_HEAP_IOCTL_ALLOC,&buf)<0) {
        perror("allocate dma heap");
    } else {
        struct dma_buf_import_sync_file import={.flags=DMA_BUF_SYNC_WRITE,.fd=fd};
        if(ioctl(buf.fd,DMA_BUF_IOCTL_IMPORT_SYNC_FILE,&import)<0) perror("import reservation");
        else {
            struct dma_buf_export_sync_file snapshot={.flags=DMA_BUF_SYNC_READ,.fd=-1};
            if(ioctl(buf.fd,DMA_BUF_IOCTL_EXPORT_SYNC_FILE,&snapshot)<0) perror("export reservation");
            else {
                struct pollfd reader={.fd=snapshot.fd,.events=POLLIN};
                reader_before=poll(&reader,1,0);
                printf("reader reservation before=%d\n",reader_before);
                writer_result=write_buffer(physical,&qi,buf.fd);
                reader_fd=snapshot.fd;
            }
        }
        close(buf.fd);
    }
    if(heap>=0) close(heap);
    VkSemaphoreSignalInfo signal={.sType=VK_STRUCTURE_TYPE_SEMAPHORE_SIGNAL_INFO,.semaphore=gate,.value=value};
    VK_OK(vkSignalSemaphore(device,&signal));
    int after=poll(&wait_fd,1,2000);
    printf("before=%d after=%d events=%d\n",before,after,wait_fd.revents);
    struct pollfd reader={.fd=reader_fd,.events=POLLIN};
    int reader_after=reader_fd>=0 ? poll(&reader,1,2000) : -1;
    printf("reader reservation after=%d events=%d\n",reader_after,reader.revents);
    if(reader_fd>=0) close(reader_fd);
    if(fd>=0) close(fd);
    VK_OK(vkDeviceWaitIdle(device));
    vkDestroyFence(device,fence,NULL);
    vkDestroySemaphore(device,gate,NULL);
    vkDestroyDevice(device,NULL);
    vkDestroyInstance(instance,NULL);
    return !(result==VK_SUCCESS && fd>=0 && before==0 && after==1 && (wait_fd.revents&POLLIN) && writer_result==0 && reader_before==0 && reader_after==1 && (reader.revents&POLLIN));
}