#include <vulkan/vulkan.h>

static bool inject_loss = false;
static VkResult probe_status(VkDevice device, VkFence fence) {
    if (inject_loss) return VK_ERROR_DEVICE_LOST;
    return vkGetFenceStatus(device, fence);
}

#define vkGetFenceStatus probe_status
#include "decode_readiness.h"
#undef vkGetFenceStatus

#include <cstdio>
#include <cstdlib>
#include <dirent.h>
#include <fcntl.h>
#include <linux/dma-heap.h>
#include <poll.h>

static void check(bool success, const char *operation) {
    if (!success) {
        std::fprintf(stderr, "Failed: %s\n", operation);
        std::exit(1);
    }
}

static unsigned descriptor_count() {
    DIR *directory = opendir("/proc/self/fd");
    check(directory != nullptr, "listing open file descriptors");
    unsigned count = 0;
    while (readdir(directory)) ++count;
    closedir(directory);
    return count;
}

static bool wait_readable(pollfd &descriptor) {
    return poll(&descriptor, 1, 500) == 1 && (descriptor.revents & POLLIN);
}

int main() {
    // This hardware fixture expects four queues on the first logical device.
    const int heap = open("/dev/dma_heap/system", O_RDONLY | O_CLOEXEC);
    check(heap >= 0, "opening the system DMA heap");
    constexpr unsigned count = 8;
    unsigned baseline = 0;
    for (unsigned round = 0; round < 12; ++round) {
        int buffers[count]{};
        pollfd fences[count]{};
        {
            DecodeReadinessPool pool;
            check(pool.initialize(), "initializing decode readiness");
            for (unsigned i = 0; i < count; ++i) {
                dma_heap_allocation_data allocation{};
                allocation.len = 4096;
                allocation.fd_flags = O_RDWR | O_CLOEXEC;
                check(ioctl(heap, DMA_HEAP_IOCTL_ALLOC, &allocation) == 0, "allocating a DMA-BUF");
                buffers[i] = allocation.fd;
                check(pool.arm(buffers[i], i + 1), "arming a write fence");

                dma_buf_export_sync_file fence{DMA_BUF_SYNC_READ, -1};
                check(ioctl(buffers[i], DMA_BUF_IOCTL_EXPORT_SYNC_FILE, &fence) == 0,
                      "exporting a consumer fence");
                fences[i] = {fence.fd, POLLIN, 0};
                check(poll(&fences[i], 1, 0) == 0, "new buffer must stay unavailable");
            }

            check(pool.signal(5), "signaling the first token on the second device");
            check(wait_readable(fences[4]), "second device must publish independently");
            check(poll(&fences[0], 1, 0) == 0, "oldest token must remain pending");
            if (round % 2) {
                inject_loss = true;
                check(!pool.arm(buffers[4], 9), "reject submission after secondary fence loss");
                inject_loss = false;
                check(!pool.arm(buffers[4], 10), "failed pool must stay closed");
            }
        }
        for (unsigned i = 0; i < count; ++i) {
            check(wait_readable(fences[i]), "destroying the pool must release every gate");
            close(fences[i].fd);
            close(buffers[i]);
        }
        const unsigned current = descriptor_count();
        if (round == 0) baseline = current;
        check(current == baseline, "descriptor count must return to baseline");
        std::printf("Round %u: %u descriptors\n", round + 1, current);
    }
    close(heap);
}
