#include <xcb/xcbext.h>
#include <xcb/shm.h>
#include <dlfcn.h>

static xcb_extension_t extension = {"MIT-SHM", 0};

xcb_shm_query_version_cookie_t xcb_shm_query_version(xcb_connection_t *c) {
    const xcb_query_extension_reply_t *ext = xcb_get_extension_data(c, &extension);
    if (!ext || !ext->present) return (xcb_shm_query_version_cookie_t){0};
    xcb_shm_query_version_cookie_t (*query)(xcb_connection_t *) =
        dlsym(RTLD_NEXT, "xcb_shm_query_version");
    if (!query) query = dlsym(dlopen("libxcb-shm.so.0", RTLD_LAZY), "xcb_shm_query_version");
    return query(c);
}

xcb_shm_query_version_reply_t *xcb_shm_query_version_reply(
    xcb_connection_t *c, xcb_shm_query_version_cookie_t cookie, xcb_generic_error_t **error) {
    if (!cookie.sequence) {
        if (error) *error = NULL;
        return NULL;
    }
    return xcb_wait_for_reply(c, cookie.sequence, error);
}
