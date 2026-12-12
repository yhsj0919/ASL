#include <stdio.h>
#include <unistd.h>
#include <vulkan/vulkan.h>
static void check_linear_memory(VkPhysicalDevice physical,VkDevice device,VkImage image,const VkImageCreateInfo *info,int bad_uv_offset) {
    VkMemoryRequirements requirement;
    vkGetImageMemoryRequirements(device,image,&requirement);
    VkPhysicalDeviceMemoryProperties memory;
    vkGetPhysicalDeviceMemoryProperties(physical,&memory);
    uint32_t type=0;
    while (type<memory.memoryTypeCount && !(requirement.memoryTypeBits&(1u<<type))) type++;
    if (type==memory.memoryTypeCount) { vkDestroyImage(device,image,NULL); return; }
    const VkMemoryDedicatedAllocateInfo dedicated={
        .sType=VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO,.image=image
    };
    const VkExportMemoryAllocateInfo export_info={
        .sType=VK_STRUCTURE_TYPE_EXPORT_MEMORY_ALLOCATE_INFO,.pNext=&dedicated,
        .handleTypes=VK_EXTERNAL_MEMORY_HANDLE_TYPE_DMA_BUF_BIT_EXT
    };
    VkMemoryAllocateInfo allocation={
        .sType=VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,.pNext=&export_info,
        .allocationSize=requirement.size,.memoryTypeIndex=type
    };
    VkDeviceMemory backing=VK_NULL_HANDLE;
    VkResult allocated=vkAllocateMemory(device,&allocation,NULL,&backing);
    VkResult bound=VK_ERROR_INITIALIZATION_FAILED, exported=VK_ERROR_INITIALIZATION_FAILED;
    int fd=-1;
    if (allocated==VK_SUCCESS) {
        bound=vkBindImageMemory(device,image,backing,0);
        PFN_vkGetMemoryFdKHR get_fd=(PFN_vkGetMemoryFdKHR)vkGetDeviceProcAddr(device,"vkGetMemoryFdKHR");
        if (bound==VK_SUCCESS && get_fd) {
            const VkMemoryGetFdInfoKHR fd_info={
                .sType=VK_STRUCTURE_TYPE_MEMORY_GET_FD_INFO_KHR,
                .memory=backing,.handleType=VK_EXTERNAL_MEMORY_HANDLE_TYPE_DMA_BUF_BIT_EXT
            };
            exported=get_fd(device,&fd_info,&fd);
        }
    }
    VkSubresourceLayout planes[2]={0};
    if (bound==VK_SUCCESS) {
        for (unsigned i=0;i<2;i++) {
            const VkImageSubresource subresource={
                .aspectMask=i ? VK_IMAGE_ASPECT_MEMORY_PLANE_1_BIT_EXT : VK_IMAGE_ASPECT_MEMORY_PLANE_0_BIT_EXT
            };
            vkGetImageSubresourceLayout(device,image,&subresource,&planes[i]);
        }
    }
    printf("  alloc=%d bind=%d export=%d bytes=%llu planes=%llu:%llu,%llu:%llu\n",
        allocated,bound,exported,(unsigned long long)requirement.size,
        (unsigned long long)planes[0].offset,(unsigned long long)planes[0].rowPitch,
        (unsigned long long)planes[1].offset,(unsigned long long)planes[1].rowPitch);
    if (exported==VK_SUCCESS && fd>=0) {
        for (unsigned i=0;i<2;i++) {
            planes[i].size=0; planes[i].arrayPitch=0; planes[i].depthPitch=0;
        }
        if (bad_uv_offset) planes[1].offset+=planes[1].rowPitch;
        const VkExternalMemoryImageCreateInfo external={
            .sType=VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO,
            .handleTypes=VK_EXTERNAL_MEMORY_HANDLE_TYPE_DMA_BUF_BIT_EXT
        };
        const VkImageDrmFormatModifierExplicitCreateInfoEXT modifier={
            .sType=VK_STRUCTURE_TYPE_IMAGE_DRM_FORMAT_MODIFIER_EXPLICIT_CREATE_INFO_EXT,
            .pNext=&external,.drmFormatModifier=0,.drmFormatModifierPlaneCount=2,
            .pPlaneLayouts=planes
        };
        VkImageCreateInfo imported_info=*info;
        imported_info.pNext=&modifier;
        VkImage target=VK_NULL_HANDLE;
        VkDeviceMemory imported=VK_NULL_HANDLE;
        VkResult imported_image=vkCreateImage(device,&imported_info,NULL,&target);
        VkResult imported_memory=VK_ERROR_INITIALIZATION_FAILED;
        VkResult imported_bind=VK_ERROR_INITIALIZATION_FAILED;
        if (imported_image==VK_SUCCESS) {
            VkMemoryRequirements target_req;
            vkGetImageMemoryRequirements(device,target,&target_req);
            const VkMemoryDedicatedAllocateInfo dedicated_import={
                .sType=VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO,.image=target
            };
            const VkImportMemoryFdInfoKHR import_fd={
                .sType=VK_STRUCTURE_TYPE_IMPORT_MEMORY_FD_INFO_KHR,.pNext=&dedicated_import,
                .handleType=VK_EXTERNAL_MEMORY_HANDLE_TYPE_DMA_BUF_BIT_EXT,.fd=fd
            };
            VkMemoryAllocateInfo import_memory={
                .sType=VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,.pNext=&import_fd,
                .allocationSize=target_req.size,.memoryTypeIndex=type
            };
            imported_memory=vkAllocateMemory(device,&import_memory,NULL,&imported);
            if (imported_memory==VK_SUCCESS) {
                fd=-1;
                imported_bind=vkBindImageMemory(device,target,imported,0);
            }
        }
        printf("  import image=%d memory=%d bind=%d\n",imported_image,imported_memory,imported_bind);
        if (target) vkDestroyImage(device,target,NULL);
        if (imported) vkFreeMemory(device,imported,NULL);
    }
    if (fd>=0) close(fd);
    vkDestroyImage(device,image,NULL);
    if (backing) vkFreeMemory(device,backing,NULL);
}
int main(int argc,char **argv) {
    (void)argv;
    VkApplicationInfo app={.sType=VK_STRUCTURE_TYPE_APPLICATION_INFO,.apiVersion=VK_API_VERSION_1_2};
    VkInstanceCreateInfo ci={.sType=VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO,.pApplicationInfo=&app};
    VkInstance instance;
    VkResult result=vkCreateInstance(&ci,0,&instance);
    if (result!=VK_SUCCESS) return printf("instance %d\n",result),1;
    uint32_t n=1;
    VkPhysicalDevice physical;
    if (vkEnumeratePhysicalDevices(instance,&n,&physical)<0 || !n) return 2;
    VkPhysicalDeviceProperties dev;
    vkGetPhysicalDeviceProperties(physical,&dev);
    printf("%s\n",dev.deviceName);
    uint32_t family_count=0;
    vkGetPhysicalDeviceQueueFamilyProperties(physical,&family_count,NULL);
    VkQueueFamilyProperties families[family_count];
    vkGetPhysicalDeviceQueueFamilyProperties(physical,&family_count,families);
    uint32_t queue_family=0;
    while (queue_family<family_count && !(families[queue_family].queueFlags&VK_QUEUE_GRAPHICS_BIT))
        queue_family++;
    if (queue_family==family_count) return 3;
    const float priority=1.0f;
    const VkDeviceQueueCreateInfo queue={
        .sType=VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO,.queueFamilyIndex=queue_family,
        .queueCount=1,.pQueuePriorities=&priority
    };
    const char *extensions[]={
        VK_KHR_EXTERNAL_MEMORY_FD_EXTENSION_NAME,
        VK_EXT_EXTERNAL_MEMORY_DMA_BUF_EXTENSION_NAME,
        VK_EXT_IMAGE_DRM_FORMAT_MODIFIER_EXTENSION_NAME
    };
    const VkDeviceCreateInfo device_info={
        .sType=VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO,.queueCreateInfoCount=1,.pQueueCreateInfos=&queue,
        .enabledExtensionCount=3,.ppEnabledExtensionNames=extensions
    };
    VkDevice device;
    result=vkCreateDevice(physical,&device_info,NULL,&device);
    if (result!=VK_SUCCESS) return printf("device %d\n",result),4;
    const VkFormat formats[]={
        VK_FORMAT_G8_B8R8_2PLANE_420_UNORM,
        VK_FORMAT_G10X6_B10X6R10X6_2PLANE_420_UNORM_3PACK16
    };
    const VkImageUsageFlags usages[]={4,5,7,0x14,0x17};
    const VkImageCreateFlags flags[]={0,VK_IMAGE_CREATE_MUTABLE_FORMAT_BIT|VK_IMAGE_CREATE_EXTENDED_USAGE_BIT};
    const VkFormat plane_formats[][2]={
        {VK_FORMAT_R8_UNORM,VK_FORMAT_R8G8_UNORM},
        {VK_FORMAT_R10X6_UNORM_PACK16,VK_FORMAT_R10X6G10X6_UNORM_2PACK16},
    };
    for (unsigned f=0;f<2;f++) for(unsigned u=0;u<5;u++) for(unsigned g=0;g<2;g++) for(unsigned mod=0;mod<2;mod++) {
        const VkImageFormatListCreateInfo views={
            .sType=VK_STRUCTURE_TYPE_IMAGE_FORMAT_LIST_CREATE_INFO,
            .viewFormatCount=2,.pViewFormats=plane_formats[f]
        };
        const VkPhysicalDeviceExternalImageFormatInfo ext={
            .sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_EXTERNAL_IMAGE_FORMAT_INFO,
            .pNext=g ? &views : NULL,.handleType=VK_EXTERNAL_MEMORY_HANDLE_TYPE_DMA_BUF_BIT_EXT
        };
        const VkPhysicalDeviceImageDrmFormatModifierInfoEXT linear={
            .sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGE_DRM_FORMAT_MODIFIER_INFO_EXT,.pNext=&ext,
            .drmFormatModifier=0,.sharingMode=VK_SHARING_MODE_EXCLUSIVE
        };
        VkPhysicalDeviceImageFormatInfo2 input={
            .sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGE_FORMAT_INFO_2,.pNext=mod ? (const void *)&linear : (g ? (const void *)&views : NULL),
            .format=formats[f],.type=VK_IMAGE_TYPE_2D,
            .tiling=mod ? VK_IMAGE_TILING_DRM_FORMAT_MODIFIER_EXT : VK_IMAGE_TILING_LINEAR,
            .usage=usages[u],.flags=flags[g]
        };
        VkExternalImageFormatProperties ext_out={.sType=VK_STRUCTURE_TYPE_EXTERNAL_IMAGE_FORMAT_PROPERTIES};
        VkImageFormatProperties2 out={.sType=VK_STRUCTURE_TYPE_IMAGE_FORMAT_PROPERTIES_2,.pNext=mod ? &ext_out : NULL};
        result=vkGetPhysicalDeviceImageFormatProperties2(physical,&input,&out);
        const VkExternalMemoryImageCreateInfo external_create={
            .sType=VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO,
            .pNext=g ? &views : NULL,.handleTypes=VK_EXTERNAL_MEMORY_HANDLE_TYPE_DMA_BUF_BIT_EXT
        };
        const uint64_t modifier=0;
        const VkImageDrmFormatModifierListCreateInfoEXT modifier_create={
            .sType=VK_STRUCTURE_TYPE_IMAGE_DRM_FORMAT_MODIFIER_LIST_CREATE_INFO_EXT,
            .pNext=&external_create,.drmFormatModifierCount=1,.pDrmFormatModifiers=&modifier
        };
        const VkImageCreateInfo image_info={
            .sType=VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO,.flags=flags[g],
            .pNext=mod ? (const void *)&modifier_create : (g ? (const void *)&views : NULL),
            .imageType=VK_IMAGE_TYPE_2D,.format=formats[f],.extent={640,360,1},
            .mipLevels=1,.arrayLayers=1,.samples=VK_SAMPLE_COUNT_1_BIT,.tiling=input.tiling,
            .usage=usages[u],.sharingMode=VK_SHARING_MODE_EXCLUSIVE,
            .initialLayout=VK_IMAGE_LAYOUT_UNDEFINED
        };
        VkImage image;
        VkResult created=vkCreateImage(device,&image_info,NULL,&image);

        printf("fmt=%u usage=0x%02x flags=0x%03x modifier=%d result=%d external=0x%x create=%d\n",
            input.format, input.usage, input.flags, mod, result,
            ext_out.externalMemoryProperties.externalMemoryFeatures,created);
        if (created==VK_SUCCESS) {
            if (mod && !g && (input.usage==0x04 || input.usage==0x17))
                check_linear_memory(physical,device,image,&image_info,argc>1);
            else
                vkDestroyImage(device,image,NULL);
        }
    }
    vkDestroyDevice(device,NULL);
    vkDestroyInstance(instance,NULL);
}