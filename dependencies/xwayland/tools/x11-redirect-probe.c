#include <X11/Xlib.h>
#include <stdio.h>
#include <unistd.h>
extern void XCompositeRedirectSubwindows(Display *, Window, int);
int main(void)
{
    Display *display = XOpenDisplay(NULL);
    if (!display) return 1;
    XCompositeRedirectSubwindows(display, DefaultRootWindow(display), 1);
    XSync(display, False);
    puts("ASL_REDIRECT_READY");
    fflush(stdout);
    for (;;) pause();
}
