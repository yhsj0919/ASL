/* glibc opens gettext catalogs internally, outside the guest path hooks. */
#include <stddef.h>

extern void *dlsym(void *, const char *);
extern char *getenv(const char *);
extern size_t strlen(const char *);
extern int strcmp(const char *, const char *);
extern void *memcpy(void *, const void *, size_t);

char *bindtextdomain(const char *domain, const char *directory)
{
    char *(*bind_domain)(const char *, const char *) =
        (char *(*)(const char *, const char *))dlsym((void *)-1, "bindtextdomain");
    const char *root = getenv("DDNATV_ROOT");

    if (!root || !directory ||
        (strcmp(directory, "/usr/share/locale") && strcmp(directory, "/usr/share/locale-langpack")))
        return bind_domain(domain, directory);

    size_t root_size = strlen(root);
    size_t directory_size = strlen(directory) + 1;
    char path[root_size + directory_size];
    memcpy(path, root, root_size);
    memcpy(path + root_size, directory, directory_size);
    return bind_domain(domain, path);
}
