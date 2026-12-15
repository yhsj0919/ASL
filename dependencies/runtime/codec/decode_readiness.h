#pragma once

#include <algorithm>
#include <array>
#include <cerrno>
#include <cstdint>
#include <list>
#include <memory>
#include <android/log.h>
#include <android/trace.h>
#include <sys/ioctl.h>
#include <linux/dma-buf.h>
#include <unistd.h>
#include <vulkan/vulkan.h>

// Submitted fences use a separate device from Mali YUV transfer. A wait for
// capture readiness must not occupy the queue that writes that capture.
class DecodeReadiness {
public:
    DecodeReadiness() = default;
    DecodeReadiness(const DecodeReadiness &) = delete;
    DecodeReadiness &operator=(const DecodeReadiness &) = delete;

    ~DecodeReadiness() {
        if (device_) {
            signal_all();
            vkDeviceWaitIdle(device_);
            for (auto &wait : waits_) destroy(wait);
            vkDestroyDevice(device_, nullptr);
        }
        if (instance_) vkDestroyInstance(instance_, nullptr);
    }

    bool initialize() {
        VkApplicationInfo application{VK_STRUCTURE_TYPE_APPLICATION_INFO};
        application.apiVersion = VK_API_VERSION_1_2;
        VkInstanceCreateInfo instance{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
        instance.pApplicationInfo = &application;
        if (vkCreateInstance(&instance, nullptr, &instance_) != VK_SUCCESS) return false;

        uint32_t count = 1;
        VkPhysicalDevice physical = VK_NULL_HANDLE;
        const VkResult enumeration = vkEnumeratePhysicalDevices(instance_, &count, &physical);
        if ((enumeration != VK_SUCCESS && enumeration != VK_INCOMPLETE) || !count) return false;
        VkPhysicalDeviceTimelineSemaphoreFeatures timeline{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_TIMELINE_SEMAPHORE_FEATURES};
        VkPhysicalDeviceFeatures2 features{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2, &timeline};
        vkGetPhysicalDeviceFeatures2(physical, &features);
        VkPhysicalDeviceExternalSemaphoreInfo query{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_EXTERNAL_SEMAPHORE_INFO};
        query.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
        VkExternalSemaphoreProperties support{VK_STRUCTURE_TYPE_EXTERNAL_SEMAPHORE_PROPERTIES};
        vkGetPhysicalDeviceExternalSemaphoreProperties(physical, &query, &support);
        if (!timeline.timelineSemaphore || !(support.externalSemaphoreFeatures & VK_EXTERNAL_SEMAPHORE_FEATURE_EXPORTABLE_BIT))
            return false;

        uint32_t family_count = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(physical, &family_count, nullptr);
        if (!family_count) return false;
        VkQueueFamilyProperties first_family{};
        family_count = 1;
        vkGetPhysicalDeviceQueueFamilyProperties(physical, &family_count, &first_family);
        queue_count_ = std::min<unsigned>(first_family.queueCount, queues_.size());
        if (!queue_count_) return false;
        const float priorities[]{1, 1, 1, 1};
        VkDeviceQueueCreateInfo queue{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
        queue.queueCount = queue_count_;
        queue.pQueuePriorities = priorities;
        const char *extension = VK_KHR_EXTERNAL_SEMAPHORE_FD_EXTENSION_NAME;
        VkPhysicalDeviceTimelineSemaphoreFeatures enable{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_TIMELINE_SEMAPHORE_FEATURES};
        enable.timelineSemaphore = VK_TRUE;
        VkDeviceCreateInfo device{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO, &enable};
        device.queueCreateInfoCount = 1;
        device.pQueueCreateInfos = &queue;
        device.enabledExtensionCount = 1;
        device.ppEnabledExtensionNames = &extension;
        if (vkCreateDevice(physical, &device, nullptr, &device_) != VK_SUCCESS) return false;
        for (unsigned i = 0; i < queue_count_; ++i)
            vkGetDeviceQueue(device_, 0, i, &queues_[i].handle);
        get_semaphore_fd_ = reinterpret_cast<PFN_vkGetSemaphoreFdKHR>(vkGetDeviceProcAddr(device_, "vkGetSemaphoreFdKHR"));
        return get_semaphore_fd_ != nullptr;
    }

    bool arm(int dma_fd, int64_t token) {
        const bool tracing = ATrace_isEnabled();
        Wait wait{};
        wait.token = token;
        // An earlier access unit may complete after later pictures. Spread
        // pending waits across queues so a single queue's head blocks fewer frames.
        for (unsigned i = 1; i < queue_count_; ++i)
            if (queues_[i].pending < queues_[wait.queue].pending) wait.queue = i;
        VkSemaphoreTypeCreateInfo semaphore_type{VK_STRUCTURE_TYPE_SEMAPHORE_TYPE_CREATE_INFO};
        semaphore_type.semaphoreType = VK_SEMAPHORE_TYPE_TIMELINE;
        VkSemaphoreCreateInfo semaphore{VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO, &semaphore_type};
        if (vkCreateSemaphore(device_, &semaphore, nullptr, &wait.gate) != VK_SUCCESS) return false;
        VkExportSemaphoreCreateInfo export_info{VK_STRUCTURE_TYPE_EXPORT_SEMAPHORE_CREATE_INFO};
        export_info.handleTypes = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
        VkSemaphoreCreateInfo publish{VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO, &export_info};
        VkFenceCreateInfo fence{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
        if (vkCreateSemaphore(device_, &publish, nullptr, &wait.publish) != VK_SUCCESS ||
            vkCreateFence(device_, &fence, nullptr, &wait.fence) != VK_SUCCESS) {
            destroy(wait);
            return false;
        }

        const uint64_t value = 1;
        VkTimelineSemaphoreSubmitInfo timeline{VK_STRUCTURE_TYPE_TIMELINE_SEMAPHORE_SUBMIT_INFO};
        timeline.waitSemaphoreValueCount = 1;
        timeline.pWaitSemaphoreValues = &value;
        const uint64_t binary_value = 0;
        timeline.signalSemaphoreValueCount = 1;
        timeline.pSignalSemaphoreValues = &binary_value;
        const VkPipelineStageFlags stage = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
        VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO, &timeline};
        submit.waitSemaphoreCount = 1;
        submit.pWaitSemaphores = &wait.gate;
        submit.pWaitDstStageMask = &stage;
        submit.signalSemaphoreCount = 1;
        submit.pSignalSemaphores = &wait.publish;
        if (tracing) ATrace_beginSection("ASL fence vkQueueSubmit");
        const VkResult submitted = vkQueueSubmit(queues_[wait.queue].handle, 1, &submit, wait.fence);
        if (tracing) ATrace_endSection();
        if (submitted != VK_SUCCESS) {
            fail("submit", submitted, wait);
            destroy(wait);
            return false;
        }

        VkSemaphoreGetFdInfoKHR export_fd{VK_STRUCTURE_TYPE_SEMAPHORE_GET_FD_INFO_KHR};
        export_fd.semaphore = wait.publish;
        export_fd.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
        int fd = -1;
        if (tracing) ATrace_beginSection("ASL fence export sync file");
        const VkResult exported = get_semaphore_fd_(device_, &export_fd, &fd);
        if (tracing) ATrace_endSection();
        int status = -1;
        if (exported == VK_SUCCESS && fd >= 0) {
            dma_buf_import_sync_file import{DMA_BUF_SYNC_WRITE, fd};
            if (tracing) ATrace_beginSection("ASL fence import reservation");
            do { status = ioctl(dma_fd, DMA_BUF_IOCTL_IMPORT_SYNC_FILE, &import); }
            while (status < 0 && errno == EINTR);
            if (tracing) ATrace_endSection();
        }
        if (exported == VK_ERROR_DEVICE_LOST) fail("export", exported, wait);
        if (status != 0)
            __android_log_print(ANDROID_LOG_ERROR, "DroidDeckVenc", "Decode fence export=%d import=%d errno=%d",
                                exported, status, errno);
        if (fd >= 0) close(fd);
        ++queues_[wait.queue].pending;
        waits_.push_back(wait);
        if (status != 0) signal(token);
        return status == 0;
    }

    size_t pending() const {
        return waits_.size();
    }

    unsigned queue_count() const { return queue_count_; }

    bool signal(int64_t token) {
        for (auto &wait : waits_) {
            if (wait.token == token && !release(wait)) return false;
        }
        return true;
    }

    void signal_all() {
        for (auto &wait : waits_) release(wait);
    }

private:
    struct Wait {
        int64_t token = 0;
        unsigned queue = 0;
        VkSemaphore gate = VK_NULL_HANDLE;
        VkSemaphore publish = VK_NULL_HANDLE;
        VkFence fence = VK_NULL_HANDLE;
        bool released = false;
    };

    bool release(Wait &wait) {
        if (wait.released) return true;
        VkSemaphoreSignalInfo signal{VK_STRUCTURE_TYPE_SEMAPHORE_SIGNAL_INFO};
        signal.semaphore = wait.gate;
        signal.value = 1;
        const VkResult result = vkSignalSemaphore(device_, &signal);
        if (result != VK_SUCCESS) fail("signal", result, wait);
        wait.released = result == VK_SUCCESS;
        return wait.released;
    }

public:
    bool reap() {
        if (failed_) return false;
        for (auto it = waits_.begin(); it != waits_.end();) {
            // Exporting SYNC_FD transfers the semaphore payload. Keep the
            // Vulkan objects until the independent submission fence completes.
            const VkResult status = it->released ? vkGetFenceStatus(device_, it->fence) : VK_NOT_READY;
            if (status == VK_SUCCESS) {
                --queues_[it->queue].pending;
                destroy(*it);
                it = waits_.erase(it);
            } else if (status == VK_NOT_READY) {
                ++it;
            } else {
                fail("status", status, *it);
                return false;
            }
        }
        return true;
    }

private:
    bool failed_ = false;

    void fail(const char *operation, VkResult result, const Wait &wait) {
        if (failed_) return;
        failed_ = true;
        __android_log_print(ANDROID_LOG_ERROR, "DroidDeckVenc",
                            "Decode fence %s: %d queue=%u token=%lld pending=%zu",
                            operation, result, wait.queue, static_cast<long long>(wait.token), waits_.size());
    }

    void destroy(const Wait &wait) {
        if (wait.publish) vkDestroySemaphore(device_, wait.publish, nullptr);
        if (wait.fence) vkDestroyFence(device_, wait.fence, nullptr);
        if (wait.gate) vkDestroySemaphore(device_, wait.gate, nullptr);
    }

    VkInstance instance_ = VK_NULL_HANDLE;
    VkDevice device_ = VK_NULL_HANDLE;
    struct Queue {
        VkQueue handle = VK_NULL_HANDLE;
        unsigned pending = 0;
    };
    std::array<Queue, 4> queues_{};
    unsigned queue_count_ = 0;
    PFN_vkGetSemaphoreFdKHR get_semaphore_fd_ = nullptr;
    std::list<Wait> waits_;
};

class DecodeReadinessPool {
public:
    ~DecodeReadinessPool() {
        // Release gates on both devices before a device destructor waits for idle.
        primary_.signal_all();
        if (secondary_) secondary_->signal_all();
    }

    bool initialize() { return primary_.initialize(); }

    bool arm(int dma_fd, int64_t token) {
        // Both devices share the capture stream. Stop accepting pictures on a
        // failed stream, but keep signaling outstanding gates during teardown.
        const bool tracing = ATrace_isEnabled();
        if (tracing) ATrace_beginSection("ASL fence reap");
        const bool healthy = primary_.reap() && (!secondary_ || secondary_->reap());
        if (tracing) ATrace_endSection();
        if (!healthy) return false;
        const size_t primary_pending = primary_.pending();
        if (!secondary_attempted_ && primary_pending >= primary_.queue_count()) {
            secondary_attempted_ = true;
            auto secondary = std::make_unique<DecodeReadiness>();
            if (secondary->initialize()) secondary_ = std::move(secondary);
        }

        // HEVC and other reordered output can complete after a newer token.
        // Additional queues prevent more completed pictures waiting behind it.
        if (secondary_ && secondary_->pending() < primary_pending)
            return secondary_->arm(dma_fd, token);
        return primary_.arm(dma_fd, token);
    }

    bool signal(int64_t token) {
        const bool primary = primary_.signal(token);
        const bool secondary = !secondary_ || secondary_->signal(token);
        return primary && secondary;
    }

private:
    DecodeReadiness primary_;
    std::unique_ptr<DecodeReadiness> secondary_;
    bool secondary_attempted_ = false;
};
