// Isolated startup-order control. These buffers never contain video.
// Run before Plasma and create the release marker once the panel is ready.
// Start the measured FFmpeg process only after this helper has exited.
#include <fcntl.h>
#include <linux/dma-heap.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/ioctl.h>
#include <unistd.h>

int main(int argc, char **argv) {
    if (argc != 3) {
        fprintf(stderr, "usage: %s count(0..16) release-marker\n", argv[0]);
        return 2;
    }
    char *end;
    long count = strtol(argv[1], &end, 10);
    if (end == argv[1] || *end || count < 0 || count > 16 || access(argv[2], F_OK) == 0)
        return 2;

    int heap = open("/dev/dma_heap/system", O_RDONLY | O_CLOEXEC);
    if (heap < 0) {
        perror("open dma_heap");
        return 3;
    }
    for (long i = 0; i < count; ++i) {
        struct dma_heap_allocation_data block = {
            .len = 3840u * 2160 * 3 / 2,
            .fd_flags = O_RDWR | O_CLOEXEC,
        };
        if (ioctl(heap, DMA_HEAP_IOCTL_ALLOC, &block) < 0) {
            perror("DMA_HEAP_IOCTL_ALLOC");
            return 4;
        }
    }
    close(heap);
    // Process exit releases the whole set, including on partial failure.
    printf("held %ld %s\n", count, argv[2]);
    fflush(stdout);
    for (int i = 0; i < 320; ++i) {
        if (access(argv[2], F_OK) == 0)
            return 0;
        usleep(100000);
    }
    fprintf(stderr, "release marker timed out\n");
    return 5;
}
