#include "ahb_p010_spv.h"
#include "ahb_nv12_spv.h"
#include <list>
#include <memory>

class GpuYuvTransfer {
    bool p010{};
    VkInstance instance{};
    VkPhysicalDevice physical{};
    VkDevice device{};
    VkQueue queue{};
    uint32_t family{};
    VkSamplerYcbcrConversion conversion{};
    VkSampler sampler{};
    VkDescriptorSetLayout layout{};
    VkDescriptorPool descriptors{};
    VkDescriptorSet set{};
    VkPipelineLayout pipeline_layout{};
    VkPipeline pipeline{};
    VkShaderModule shader{};
    VkCommandPool commands{};
    VkCommandBuffer command{};
    VkFence fence{};
    struct LinearPlane {
        VkDeviceSize pitch{}, offset{}, alignment{}, size{};
    };
    uint32_t linear_width{}, linear_height{};
    LinearPlane linear_planes[2]{};
    static constexpr auto dma = VK_EXTERNAL_MEMORY_HANDLE_TYPE_DMA_BUF_BIT_EXT;
    static constexpr VkImageSubresourceRange color_range{VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1};
    struct Source {
        VkDevice device;
        uint64_t id{};
        VkImage image{};
        VkDeviceMemory memory{};
        VkImageView view{};
        ~Source() {
            vkDestroyImageView(device,view,nullptr);
            vkDestroyImage(device,image,nullptr);
            vkFreeMemory(device,memory,nullptr);
        }
    };
    struct Target {
        VkDevice device;
        struct stat identity{};
        VkDeviceSize bytes{};
        VkBuffer buffer{};
        VkDeviceMemory memory{};
        ~Target() {
            vkDestroyBuffer(device,buffer,nullptr);
            vkFreeMemory(device,memory,nullptr);
        }
    };
    std::list<std::unique_ptr<Source>> sources;
    std::list<std::unique_ptr<Target>> targets;
    bool failed{};
    uint64_t format_id{};
#define GPU_TRY(call) do { auto result=(call); if(result!=VK_SUCCESS){ LOG("YUV GPU %s: %d",#call,result); return false; } } while(0)
    bool init() {
        if(device) return true;
        if(instance) return false;
        VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO}; app.apiVersion=VK_API_VERSION_1_1;
        VkInstanceCreateInfo ci{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO}; ci.pApplicationInfo=&app;
        GPU_TRY(vkCreateInstance(&ci,nullptr,&instance));
        uint32_t n=1;
        GPU_TRY(vkEnumeratePhysicalDevices(instance,&n,&physical));
        if(!n) return false;
        VkPhysicalDeviceProperties properties{};
        vkGetPhysicalDeviceProperties(physical, &properties);
        // The raw identity YCbCr sampling path is validated on Mali.
        if (properties.vendorID != 0x13b5 || properties.apiVersion < VK_API_VERSION_1_1)
            return false;
        VkPhysicalDeviceExternalBufferInfo external{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_EXTERNAL_BUFFER_INFO};
        external.usage = VK_BUFFER_USAGE_STORAGE_BUFFER_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT;
        external.handleType = dma;
        VkExternalBufferProperties buffer{VK_STRUCTURE_TYPE_EXTERNAL_BUFFER_PROPERTIES};
        vkGetPhysicalDeviceExternalBufferProperties(physical, &external, &buffer);
        if (!(buffer.externalMemoryProperties.externalMemoryFeatures &
              VK_EXTERNAL_MEMORY_FEATURE_IMPORTABLE_BIT)) return false;
        vkGetPhysicalDeviceQueueFamilyProperties(physical,&n,nullptr);
        std::vector<VkQueueFamilyProperties> queues(n);
        vkGetPhysicalDeviceQueueFamilyProperties(physical,&n,queues.data());
        while(family<n && !(queues[family].queueFlags&VK_QUEUE_COMPUTE_BIT)) ++family;
        if(family==n) return false;
        float priority=1;
        VkDeviceQueueCreateInfo qi{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
        qi.queueFamilyIndex=family; qi.queueCount=1; qi.pQueuePriorities=&priority;
        const char *ext[]={VK_KHR_EXTERNAL_MEMORY_FD_EXTENSION_NAME,VK_EXT_EXTERNAL_MEMORY_DMA_BUF_EXTENSION_NAME,
          VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME,VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME};
        VkPhysicalDeviceSamplerYcbcrConversionFeatures yuv{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SAMPLER_YCBCR_CONVERSION_FEATURES};
        yuv.samplerYcbcrConversion=VK_TRUE;
        VkDeviceCreateInfo di{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO,&yuv};
        di.queueCreateInfoCount=1; di.pQueueCreateInfos=&qi; di.enabledExtensionCount=4; di.ppEnabledExtensionNames=ext;
        GPU_TRY(vkCreateDevice(physical,&di,nullptr,&device));
        vkGetDeviceQueue(device,family,0,&queue);
        return true;
    }
    bool setup(const VkAndroidHardwareBufferFormatPropertiesANDROID &format) {
        if (fence) return format_id == format.externalFormat;
        VkExternalFormatANDROID external{VK_STRUCTURE_TYPE_EXTERNAL_FORMAT_ANDROID};
        external.externalFormat=format.externalFormat;
        VkSamplerYcbcrConversionCreateInfo yc{VK_STRUCTURE_TYPE_SAMPLER_YCBCR_CONVERSION_CREATE_INFO,&external};
        yc.components=format.samplerYcbcrConversionComponents;
        yc.xChromaOffset=format.suggestedXChromaOffset; yc.yChromaOffset=format.suggestedYChromaOffset;
        GPU_TRY(vkCreateSamplerYcbcrConversion(device,&yc,nullptr,&conversion));
        VkSamplerYcbcrConversionInfo conversion_info{VK_STRUCTURE_TYPE_SAMPLER_YCBCR_CONVERSION_INFO}; conversion_info.conversion=conversion;
        VkSamplerCreateInfo sampler_info{VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO,&conversion_info};
        sampler_info.addressModeU=sampler_info.addressModeV=sampler_info.addressModeW=VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        GPU_TRY(vkCreateSampler(device,&sampler_info,nullptr,&sampler));
        VkDescriptorSetLayoutBinding bindings[]{
          {0,VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER,1,VK_SHADER_STAGE_COMPUTE_BIT,&sampler},
          {1,VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,1,VK_SHADER_STAGE_COMPUTE_BIT,nullptr}};
        VkDescriptorSetLayoutCreateInfo li{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO}; li.bindingCount=2; li.pBindings=bindings;
        GPU_TRY(vkCreateDescriptorSetLayout(device,&li,nullptr,&layout));
        VkDescriptorPoolSize sizes[]={{VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER,8},{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,1}};
        VkDescriptorPoolCreateInfo dp{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO}; dp.maxSets=1; dp.poolSizeCount=2; dp.pPoolSizes=sizes;
        GPU_TRY(vkCreateDescriptorPool(device,&dp,nullptr,&descriptors));
        VkDescriptorSetAllocateInfo si{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO}; si.descriptorPool=descriptors; si.descriptorSetCount=1; si.pSetLayouts=&layout;
        GPU_TRY(vkAllocateDescriptorSets(device,&si,&set));
        VkPushConstantRange range{VK_SHADER_STAGE_COMPUTE_BIT,0,4 * sizeof(uint32_t)};
        VkPipelineLayoutCreateInfo pl{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO}; pl.setLayoutCount=1; pl.pSetLayouts=&layout;
        pl.pushConstantRangeCount=1; pl.pPushConstantRanges=&range;
        GPU_TRY(vkCreatePipelineLayout(device,&pl,nullptr,&pipeline_layout));
        VkShaderModuleCreateInfo sm{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO}; sm.codeSize=p010 ? sizeof(p010_shader) : sizeof(nv12_shader); sm.pCode=p010 ? p010_shader : nv12_shader;
        GPU_TRY(vkCreateShaderModule(device,&sm,nullptr,&shader));
        VkComputePipelineCreateInfo cp{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
        cp.stage={VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO,nullptr,0,VK_SHADER_STAGE_COMPUTE_BIT,shader,"main",nullptr}; cp.layout=pipeline_layout;
        GPU_TRY(vkCreateComputePipelines(device,VK_NULL_HANDLE,1,&cp,nullptr,&pipeline));
        VkCommandPoolCreateInfo pi{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO}; pi.queueFamilyIndex=family; pi.flags=VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
        GPU_TRY(vkCreateCommandPool(device,&pi,nullptr,&commands));
        VkCommandBufferAllocateInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO}; bi.commandPool=commands; bi.commandBufferCount=1;
        GPU_TRY(vkAllocateCommandBuffers(device,&bi,&command));
        VkFenceCreateInfo fi{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
        GPU_TRY(vkCreateFence(device,&fi,nullptr,&fence));
        format_id=format.externalFormat;
        return true;
    }
    bool import_source(Source &f, AHardwareBuffer *ahb, const AHardwareBuffer_Desc &desc) {
        auto ahb_props=(PFN_vkGetAndroidHardwareBufferPropertiesANDROID)vkGetDeviceProcAddr(device,"vkGetAndroidHardwareBufferPropertiesANDROID");
        if (!ahb_props) return false;
        VkAndroidHardwareBufferFormatPropertiesANDROID format{VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_FORMAT_PROPERTIES_ANDROID};
        VkAndroidHardwareBufferPropertiesANDROID props{VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID,&format};
        GPU_TRY(ahb_props(device,ahb,&props));
        if (!format.externalFormat || !props.memoryTypeBits || !setup(format)) return false;
        VkExternalFormatANDROID external{VK_STRUCTURE_TYPE_EXTERNAL_FORMAT_ANDROID};
        external.externalFormat=format.externalFormat;
        VkExternalMemoryImageCreateInfo ext_image{VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO,&external};
        ext_image.handleTypes=VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;
        VkImageCreateInfo image{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO,&ext_image};
        image.imageType=VK_IMAGE_TYPE_2D; image.extent={desc.width,desc.height,1}; image.mipLevels=1; image.arrayLayers=1;
        image.samples=VK_SAMPLE_COUNT_1_BIT; image.usage=VK_IMAGE_USAGE_SAMPLED_BIT;
        GPU_TRY(vkCreateImage(device,&image,nullptr,&f.image));
        VkMemoryDedicatedAllocateInfo dedicated{VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO}; dedicated.image=f.image;
        VkImportAndroidHardwareBufferInfoANDROID in{VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID,&dedicated};
        in.buffer=ahb;
        VkMemoryAllocateInfo alloc{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,&in};
        alloc.allocationSize=props.allocationSize; alloc.memoryTypeIndex=__builtin_ctz(props.memoryTypeBits);
        GPU_TRY(vkAllocateMemory(device,&alloc,nullptr,&f.memory));
        GPU_TRY(vkBindImageMemory(device,f.image,f.memory,0));
        VkSamplerYcbcrConversionInfo yc{VK_STRUCTURE_TYPE_SAMPLER_YCBCR_CONVERSION_INFO};
        yc.conversion=conversion;
        VkImageViewCreateInfo view{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO,&yc};
        view.image=f.image;
        view.viewType=VK_IMAGE_VIEW_TYPE_2D;
        view.subresourceRange=color_range;
        GPU_TRY(vkCreateImageView(device,&view,nullptr,&f.view));
        return true;
    }

    bool import_target(Target &f, int fd, VkDeviceSize bytes, bool copy=false) {
        auto fd_props=(PFN_vkGetMemoryFdPropertiesKHR)vkGetDeviceProcAddr(device,"vkGetMemoryFdPropertiesKHR");
        if (!fd_props) return false;
        VkExternalMemoryBufferCreateInfo ext_buffer{VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_BUFFER_CREATE_INFO}; ext_buffer.handleTypes=dma;
        VkBufferCreateInfo buffer{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO,&ext_buffer};
        buffer.size=bytes; buffer.usage=copy ? VK_BUFFER_USAGE_TRANSFER_SRC_BIT|VK_BUFFER_USAGE_TRANSFER_DST_BIT : VK_BUFFER_USAGE_STORAGE_BUFFER_BIT|VK_BUFFER_USAGE_TRANSFER_DST_BIT;
        GPU_TRY(vkCreateBuffer(device,&buffer,nullptr,&f.buffer));
        VkMemoryRequirements req{}; vkGetBufferMemoryRequirements(device,f.buffer,&req);
        VkMemoryFdPropertiesKHR fp{VK_STRUCTURE_TYPE_MEMORY_FD_PROPERTIES_KHR};
        GPU_TRY(fd_props(device,dma,fd,&fp));
        uint32_t bits=fp.memoryTypeBits&req.memoryTypeBits;
        auto length=lseek(fd,0,SEEK_END);
        if(!bits || length<0 || VkDeviceSize(length)<req.size) return false;
        int import_fd=dup(fd); if(import_fd<0) return false;
        VkMemoryDedicatedAllocateInfo dedicated{VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO}; dedicated.buffer=f.buffer;
        VkImportMemoryFdInfoKHR imp{VK_STRUCTURE_TYPE_IMPORT_MEMORY_FD_INFO_KHR,&dedicated};
        imp.handleType=dma; imp.fd=import_fd;
        VkMemoryAllocateInfo alloc{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,&imp}; alloc.allocationSize=length; alloc.memoryTypeIndex=__builtin_ctz(bits);
        auto result=vkAllocateMemory(device,&alloc,nullptr,&f.memory);
        if(result!=VK_SUCCESS){ close(import_fd); LOG("YUV GPU import DMA-BUF: %d",result); return false; }
        GPU_TRY(vkBindBufferMemory(device,f.buffer,f.memory,0));
        return true;
    }
public:
    explicit GpuYuvTransfer(bool ten_bit = false) : p010(ten_bit) {}
    bool available() { return init(); }

    // Used only by the encoder. Both buffers have verified linear Y/UV layout.
    bool copy_linear(int src, int dst, unsigned width_bytes, unsigned height,
                     unsigned sp, unsigned suv, unsigned dp, unsigned duv) {
        if (failed || !width_bytes || !height || height%2 || (width_bytes|sp|dp|suv|duv)%4 ||
            width_bytes>sp || width_bytes>dp || uint64_t(sp)*height>suv || uint64_t(dp)*height>duv)
            return false;
        failed=true;
        if (!init()) return false;
        if (!commands) {
            VkPhysicalDeviceExternalBufferInfo info{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_EXTERNAL_BUFFER_INFO};
            info.usage=VK_BUFFER_USAGE_TRANSFER_SRC_BIT|VK_BUFFER_USAGE_TRANSFER_DST_BIT;
            info.handleType=dma;
            VkExternalBufferProperties props{VK_STRUCTURE_TYPE_EXTERNAL_BUFFER_PROPERTIES};
            vkGetPhysicalDeviceExternalBufferProperties(physical,&info,&props);
            if (!(props.externalMemoryProperties.externalMemoryFeatures &
                VK_EXTERNAL_MEMORY_FEATURE_IMPORTABLE_BIT)) return false;
            VkCommandPoolCreateInfo pi{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
            pi.queueFamilyIndex=family;
            pi.flags=VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
            GPU_TRY(vkCreateCommandPool(device,&pi,nullptr,&commands));
            VkCommandBufferAllocateInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
            bi.commandPool=commands;
            bi.commandBufferCount=1;
            GPU_TRY(vkAllocateCommandBuffers(device,&bi,&command));
            VkFenceCreateInfo fi{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
            GPU_TRY(vkCreateFence(device,&fi,nullptr,&fence));
        }
        const int fds[]={src,dst};
        VkBuffer buffers[2];
        VkBufferMemoryBarrier barriers[2]{};
        struct stat ids[2]{};
        for (unsigned i=0;i<2;i++) {
            if (fstat(fds[i],&ids[i])) return false;
            if (i && ids[0].st_dev==ids[1].st_dev && ids[0].st_ino==ids[1].st_ino) return false;
            const VkDeviceSize bytes=(i?duv:suv)+VkDeviceSize(i?dp:sp)*(height/2-1)+width_bytes;
            if (ids[i].st_size<0 || bytes>VkDeviceSize(ids[i].st_size)) return false;
            auto it=std::find_if(targets.begin(),targets.end(),[&](auto &t){
                return t->bytes==bytes && t->identity.st_dev==ids[i].st_dev && t->identity.st_ino==ids[i].st_ino;
            });
            if (it==targets.end()) {
                auto item=std::unique_ptr<Target>(new Target{device,ids[i],bytes});
                if (!import_target(*item,fds[i],bytes,true)) return false;
                targets.push_front(std::move(item));
                if (targets.size()>16) targets.pop_back();
            } else targets.splice(targets.begin(),targets,it);
            buffers[i]=targets.front()->buffer;
            auto &b=barriers[i];
            b.sType=VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER;
            b.srcQueueFamilyIndex=VK_QUEUE_FAMILY_FOREIGN_EXT;
            b.dstQueueFamilyIndex=family;
            b.buffer=buffers[i];
            b.size=VK_WHOLE_SIZE;
            b.dstAccessMask=i?VK_ACCESS_TRANSFER_WRITE_BIT:VK_ACCESS_TRANSFER_READ_BIT;
        }
        GPU_TRY(vkResetCommandBuffer(command,0));
        VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        GPU_TRY(vkBeginCommandBuffer(command,&begin));
        vkCmdPipelineBarrier(command,VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,
            0,0,nullptr,2,barriers,0,nullptr);
        for (unsigned plane=0;plane<2;plane++) {
            const unsigned h=height>>plane;
            VkBufferCopy region{plane?suv:0u,plane?duv:0u,width_bytes};
            if (sp==dp && dp==width_bytes) region.size*=h;
            for (unsigned y=0;y<h;y++) {
                vkCmdCopyBuffer(command,buffers[0],buffers[1],1,&region);
                if (region.size!=width_bytes) break;
                region.srcOffset+=sp;
                region.dstOffset+=dp;
            }
        }
        for (auto &b:barriers) {
            std::swap(b.srcQueueFamilyIndex,b.dstQueueFamilyIndex);
            std::swap(b.srcAccessMask,b.dstAccessMask);
        }
        vkCmdPipelineBarrier(command,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,
            0,0,nullptr,2,barriers,0,nullptr);
        GPU_TRY(vkEndCommandBuffer(command));
        VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
        submit.commandBufferCount=1;
        submit.pCommandBuffers=&command;
        GPU_TRY(vkResetFences(device,1,&fence));
        GPU_TRY(vkQueueSubmit(queue,1,&submit,fence));
        GPU_TRY(vkWaitForFences(device,1,&fence,VK_TRUE,UINT64_MAX));
        failed=false;
        return true;
    }

    void release_target(int fd) {
        struct stat identity{};
        if (fd < 0 || fstat(fd, &identity)) return;
        targets.remove_if([&](const auto &target) {
            return target->identity.st_dev == identity.st_dev && target->identity.st_ino == identity.st_ino;
        });
    }

    ~GpuYuvTransfer() {
        if (device) {
            sources.clear();
            targets.clear();
            vkDestroyFence(device,fence,nullptr);
            vkDestroyCommandPool(device,commands,nullptr);
            vkDestroyPipeline(device,pipeline,nullptr);
            vkDestroyShaderModule(device,shader,nullptr);
            vkDestroyPipelineLayout(device,pipeline_layout,nullptr);
            vkDestroyDescriptorPool(device,descriptors,nullptr);
            vkDestroyDescriptorSetLayout(device,layout,nullptr);
            vkDestroySampler(device,sampler,nullptr);
            vkDestroySamplerYcbcrConversion(device,conversion,nullptr);
            vkDestroyDevice(device,nullptr);
        }
        if (instance) vkDestroyInstance(instance,nullptr);
    }

    bool can_sample_linear_yuv(uint32_t width, uint32_t height, uint32_t pitch,
                                uint32_t uv_offset, uint32_t size) {
        if (!device || !width || !height || (width | height) & 1) return false;
        if (width != linear_width || height != linear_height) {
            linear_width = width;
            linear_height = height;
            for (unsigned i = 0; i < 2; ++i) {
                auto &plane = linear_planes[i];
                plane = {};
                VkImageCreateInfo ci{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
                ci.imageType = VK_IMAGE_TYPE_2D;
                ci.format = p010 ? (i ? VK_FORMAT_R16G16_UNORM : VK_FORMAT_R16_UNORM)
                                 : (i ? VK_FORMAT_R8G8_UNORM : VK_FORMAT_R8_UNORM);
                ci.extent = {width >> i, height >> i, 1};
                ci.mipLevels = ci.arrayLayers = 1;
                ci.samples = VK_SAMPLE_COUNT_1_BIT;
                ci.tiling = VK_IMAGE_TILING_LINEAR;
                ci.usage = VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT |
                           VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT |
                           VK_IMAGE_USAGE_INPUT_ATTACHMENT_BIT;
                VkImage image{};
                if (vkCreateImage(device, &ci, nullptr, &image) != VK_SUCCESS) continue;
                VkImageSubresource sub{VK_IMAGE_ASPECT_COLOR_BIT, 0, 0};
                VkSubresourceLayout layout{};
                VkMemoryRequirements requirements{};
                vkGetImageSubresourceLayout(device, image, &sub, &layout);
                vkGetImageMemoryRequirements(device, image, &requirements);
                vkDestroyImage(device, image, nullptr);
                // Check the texel range of the existing DMA-BUF. A private Vulkan
                // allocation may reserve additional space beyond that range.
                plane = {layout.rowPitch, layout.offset, requirements.alignment, layout.size};
            }
        }
        const VkDeviceSize offsets[]{0, uv_offset};
        for (unsigned i = 0; i < 2; ++i) {
            const auto &plane = linear_planes[i];
            if (pitch != plane.pitch || !plane.alignment || !plane.size ||
                offsets[i] < plane.offset) return false;
            const VkDeviceSize bind_offset = offsets[i] - plane.offset;
            const VkDeviceSize limit = i ? size : uv_offset;
            if (bind_offset % plane.alignment || bind_offset > limit ||
                plane.size > limit - bind_offset) return false;
        }
        return true;
    }

    bool write(AHardwareBuffer *ahb,int fd,uint32_t w,uint32_t h,uint32_t stride,uint32_t rows) {
        if (failed) return false;
        failed=true;
        if (write_frame(ahb,fd,w,h,stride,rows)) failed=false;
        return !failed;
    }

private:
    bool write_frame(AHardwareBuffer *ahb,int fd,uint32_t w,uint32_t h,uint32_t stride,uint32_t rows) {
        if (!ahb || !w || !h || w%4 || h%2 || stride%4 || rows%2 || w>stride || h>rows || !init()) return false;
        const uint32_t dimensions[]{w,h,stride,rows};
        const VkDeviceSize bytes=VkDeviceSize(stride)*rows*3/2;
        AHardwareBuffer_Desc desc{};
        AHardwareBuffer_describe(ahb,&desc);
        uint64_t id=0;
        struct stat identity{};
        if (desc.width!=w || desc.height<h || AHardwareBuffer_getId(ahb,&id) || fstat(fd,&identity)) return false;
        auto src_entry=std::find_if(sources.begin(),sources.end(),[id](const auto &s){ return s->id==id; });
        const bool import_src=src_entry==sources.end();
        if (import_src) {
            auto entry=std::unique_ptr<Source>(new Source{device,id});
            if (!import_source(*entry,ahb,desc)) return false;
            sources.push_front(std::move(entry));
            if (sources.size()>16) sources.pop_back();
        } else {
            sources.splice(sources.begin(),sources,src_entry);
        }
        auto dst_entry=std::find_if(targets.begin(),targets.end(),[&](const auto &t){
            return t->bytes==bytes && t->identity.st_dev==identity.st_dev && t->identity.st_ino==identity.st_ino;
        });
        const bool import_dst=dst_entry==targets.end();
        if (import_dst) {
            auto entry=std::unique_ptr<Target>(new Target{device,identity,bytes});
            if (!import_target(*entry,fd,bytes)) return false;
            targets.push_front(std::move(entry));
            // Each active capture slot owns one target and removes it on replacement.
            if (targets.size() > VDEC_MAX_SURFACES) targets.pop_back();
        } else {
            targets.splice(targets.begin(),targets,dst_entry);
        }
        const auto *src=sources.front().get();
        const auto *dst=targets.front().get();
        GPU_TRY(vkResetCommandBuffer(command,0));
        VkDescriptorImageInfo texture{sampler,src->view,VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
        VkDescriptorBufferInfo output{dst->buffer,0,bytes};
        VkWriteDescriptorSet writes[]={{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET,nullptr,set,0,0,1,VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER,&texture},
          {VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET,nullptr,set,1,0,1,VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,nullptr,&output}};
        vkUpdateDescriptorSets(device,2,writes,0,nullptr);
        VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO}; GPU_TRY(vkBeginCommandBuffer(command,&begin));
        VkImageMemoryBarrier acquire{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
        acquire.dstAccessMask=VK_ACCESS_SHADER_READ_BIT; acquire.oldLayout=VK_IMAGE_LAYOUT_GENERAL; acquire.newLayout=texture.imageLayout;
        acquire.srcQueueFamilyIndex=VK_QUEUE_FAMILY_FOREIGN_EXT; acquire.dstQueueFamilyIndex=family;
        acquire.image=src->image; acquire.subresourceRange=color_range;
        vkCmdPipelineBarrier(command,VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,0,0,nullptr,0,nullptr,1,&acquire);
        vkCmdBindPipeline(command,VK_PIPELINE_BIND_POINT_COMPUTE,pipeline);
        vkCmdBindDescriptorSets(command,VK_PIPELINE_BIND_POINT_COMPUTE,pipeline_layout,0,1,&set,0,nullptr);
        vkCmdPushConstants(command,pipeline_layout,VK_SHADER_STAGE_COMPUTE_BIT,0,sizeof(dimensions),dimensions);
        vkCmdDispatch(command,(w+31)/32,(h+7)/8,1);
        std::swap(acquire.oldLayout,acquire.newLayout);
        std::swap(acquire.srcQueueFamilyIndex,acquire.dstQueueFamilyIndex);
        acquire.srcAccessMask=VK_ACCESS_SHADER_READ_BIT; acquire.dstAccessMask=0;
        VkMemoryBarrier publish{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
        publish.srcAccessMask=VK_ACCESS_SHADER_WRITE_BIT; publish.dstAccessMask=VK_ACCESS_HOST_READ_BIT;
        vkCmdPipelineBarrier(command,VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,VK_PIPELINE_STAGE_HOST_BIT,0,1,&publish,0,nullptr,1,&acquire);
        GPU_TRY(vkEndCommandBuffer(command));
        VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO}; submit.commandBufferCount=1; submit.pCommandBuffers=&command;
        GPU_TRY(vkResetFences(device,1,&fence));
        ATrace_beginSection("ASL YUV queue submit");
        VkResult status = vkQueueSubmit(queue, 1, &submit, fence);
        ATrace_endSection();
        GPU_TRY(status);
        ATrace_beginSection("ASL YUV fence wait");
        status = vkWaitForFences(device, 1, &fence, VK_TRUE, UINT64_MAX);
        ATrace_endSection();
        GPU_TRY(status);
        return true;
    }
#undef GPU_TRY
};
