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

/* Some libraries translate strings before binding a catalog directory. */
extern char *textdomain(const char *);
extern char *program_invocation_short_name;

static const char *bind_default_directory(const char *domain)
{
    if (!domain) {
        domain = textdomain(NULL);
        /* Ubuntu's keyring daemon can be built without registering its domain. */
        if (!strcmp(domain, "messages") &&
            !strcmp(program_invocation_short_name, "gnome-keyring-daemon"))
            domain = "gnome-keyring";
    }
    const char *directory = bindtextdomain(domain, NULL);
    if (directory && !strcmp(directory, "/usr/share/locale"))
        bindtextdomain(domain, directory);
    return domain;
}

char *dcgettext(const char *domain, const char *message, int category)
{
    char *(*translate)(const char *, const char *, int) =
        (char *(*)(const char *, const char *, int))dlsym((void *)-1, "dcgettext");
    return translate(bind_default_directory(domain), message, category);
}

char *dgettext(const char *domain, const char *message)
{
    char *(*translate)(const char *, const char *) =
        (char *(*)(const char *, const char *))dlsym((void *)-1, "dgettext");
    return translate(bind_default_directory(domain), message);
}

char *gettext(const char *message)
{
    return dgettext(NULL, message);
}
