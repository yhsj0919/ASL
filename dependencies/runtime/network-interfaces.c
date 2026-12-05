#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <ifaddrs.h>
#include <net/if.h>
#include <netpacket/packet.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <unistd.h>

static int restricted(void)
{
    return errno == EACCES || errno == EPERM;
}

static struct ifreq *ipv4_requests(int fd, size_t *count)
{
    /* Android can deny route netlink while allowing legacy interface ioctls. */
    struct ifreq *requests = NULL;
    for (size_t capacity = 16; ; capacity *= 2) {
        struct ifreq *next = realloc(requests, capacity * sizeof(*requests));
        if (!next)
            break;
        requests = next;
        struct ifconf list = {
            .ifc_len = capacity * sizeof(*requests), .ifc_req = requests
        };
        if (ioctl(fd, SIOCGIFCONF, &list) < 0)
            break;
        if ((size_t)list.ifc_len + sizeof(*requests) < capacity * sizeof(*requests)) {
            *count = list.ifc_len / sizeof(*requests);
            return requests;
        }
    }
    free(requests);
    return NULL;
}

struct if_nameindex *if_nameindex(void)
{
    struct if_nameindex *(*original)(void) = dlsym(RTLD_NEXT, "if_nameindex");
    struct if_nameindex *result = original();
    if (result || !restricted())
        return result;

    int fd = socket(AF_INET, SOCK_DGRAM | SOCK_CLOEXEC, 0);
    if (fd < 0)
        return NULL;
    size_t count = 0, used = 0;
    struct ifreq *requests = ipv4_requests(fd, &count);
    if (requests)
        result = calloc(count + 1, sizeof(*result));
    for (size_t i = 0; result && i < count; i++) {
        struct ifreq request = requests[i];
        if (ioctl(fd, SIOCGIFINDEX, &request) < 0)
            continue;
        size_t j = 0;
        while (j < used && result[j].if_index != (unsigned)request.ifr_ifindex)
            j++;
        if (j != used)
            continue;
        result[used].if_name = strndup(request.ifr_name, IFNAMSIZ);
        if (!result[used].if_name) {
            if_freenameindex(result);
            result = NULL;
            break;
        }
        result[used++].if_index = request.ifr_ifindex;
    }
    int error = errno;
    free(requests);
    close(fd);
    errno = error;
    return result;
}

struct interface_address {
    struct ifaddrs info;
    struct sockaddr address, netmask, other;
    struct sockaddr_ll link;
    char name[IFNAMSIZ];
};

static void append(struct interface_address *entry, struct ifaddrs ***tail,
                   const struct ifreq *request, unsigned flags)
{
    memcpy(entry->name, request->ifr_name, IFNAMSIZ - 1);
    entry->info.ifa_name = entry->name;
    entry->info.ifa_flags = flags;
    **tail = &entry->info;
    *tail = &entry->info.ifa_next;
}

int getifaddrs(struct ifaddrs **result)
{
    int (*original)(struct ifaddrs **) = dlsym(RTLD_NEXT, "getifaddrs");
    int status = original(result);
    if (status == 0 || !restricted())
        return status;

    int fd = socket(AF_INET, SOCK_DGRAM | SOCK_CLOEXEC, 0);
    if (fd < 0)
        return -1;
    size_t count = 0, used = 0;
    struct ifreq *requests = ipv4_requests(fd, &count);
    /* glibc's freeifaddrs frees the whole list as one contiguous allocation. */
    struct interface_address *entries = requests ? calloc(count ? 2 * count : 1, sizeof(*entries)) : NULL;
    struct ifaddrs *first = NULL, **tail = &first;
    for (size_t i = 0; entries && i < count; i++) {
        struct ifreq request = requests[i];
        if (ioctl(fd, SIOCGIFFLAGS, &request) < 0)
            continue;
        unsigned flags = (unsigned short)request.ifr_flags;
        if (ioctl(fd, SIOCGIFINDEX, &request) == 0) {
            size_t j = 0;
            while (j < used && entries[j].link.sll_ifindex != request.ifr_ifindex)
                j++;
            if (j == used) {
                struct interface_address *link = &entries[used++];
                link->link.sll_family = AF_PACKET;
                link->link.sll_ifindex = request.ifr_ifindex;
                link->info.ifa_addr = (struct sockaddr *)&link->link;
                append(link, &tail, &request, flags);
            }
        }
        struct interface_address *ip = &entries[used++];
        ip->address = requests[i].ifr_addr;
        ip->info.ifa_addr = &ip->address;
        if (ioctl(fd, SIOCGIFNETMASK, &request) == 0) {
            ip->netmask = request.ifr_netmask;
            ip->info.ifa_netmask = &ip->netmask;
        }
        if ((flags & IFF_POINTOPOINT) && ioctl(fd, SIOCGIFDSTADDR, &request) == 0) {
            ip->other = request.ifr_dstaddr;
            ip->info.ifa_dstaddr = &ip->other;
        } else if ((flags & IFF_BROADCAST) && ioctl(fd, SIOCGIFBRDADDR, &request) == 0) {
            ip->other = request.ifr_broadaddr;
            ip->info.ifa_broadaddr = &ip->other;
        }
        append(ip, &tail, &request, flags);
    }
    int error = errno;
    free(requests);
    close(fd);
    if (!entries) {
        errno = error;
        return -1;
    }
    if (!first)
        free(entries);
    *result = first;
    return 0;
}
