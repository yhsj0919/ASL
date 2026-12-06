#include <X11/Xlib.h>
#include <stdio.h>

extern void XCompositeRedirectSubwindows(Display *, Window, int);

static int handle_x_error(Display *display, XErrorEvent *error)
{
    if (error->error_code == BadWindow) return 0;
    char message[128];
    XGetErrorText(display, error->error_code, message, sizeof(message));
    fprintf(stderr, "ASL X11 redirect: %s\n", message);
    return 0;
}

static void align_host_window(Display *display, Window root, Window window)
{
    XWindowAttributes host, client;
    if (!XGetWindowAttributes(display, root, &host) ||
        !XGetWindowAttributes(display, window, &client))
        return;

    // ASL displays a root-sized top-level at the output origin. Keep the
    // X11 pointer range aligned when a client initially positions it elsewhere.
    if (client.map_state != IsUnmapped && !client.override_redirect &&
        client.class == InputOutput && client.border_width == 0 &&
        client.width == host.width && client.height == host.height &&
        (client.x != 0 || client.y != 0))
        XMoveWindow(display, window, 0, 0);
}

int main(void)
{
    Display *display = XOpenDisplay(NULL);
    if (!display) return 1;
    Window root = DefaultRootWindow(display);
    XCompositeRedirectSubwindows(display, root, 1);
    XSelectInput(display, root, SubstructureNotifyMask);
    XSync(display, False);
    XSetErrorHandler(handle_x_error);
    puts("ASL_REDIRECT_READY");
    fflush(stdout);

    for (;;) {
        XEvent event;
        XNextEvent(display, &event);
        if (event.type == MapNotify)
            align_host_window(display, root, event.xmap.window);
        else if (event.type == ConfigureNotify &&
                 (event.xconfigure.x != 0 || event.xconfigure.y != 0))
            align_host_window(display, root, event.xconfigure.window);
    }
}
