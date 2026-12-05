/* GTK3 module for the ASL desktop appearance settings. */
#include <gtk/gtk.h>
#include <gmodule.h>

static const char scheme_path[] = "/opt/asl-x11/gtk/color-scheme";

static void apply_color_scheme(GdkScreen *screen)
{
    char *scheme = NULL;
    if (!g_file_get_contents(scheme_path, &scheme, NULL, NULL))
        return;

    g_strchomp(scheme);
    gboolean dark = g_str_equal(scheme, "prefer-dark");
    GtkSettings *settings = gtk_settings_get_for_screen(screen);
    char *theme = NULL;
    g_object_get(settings, "gtk-theme-name", &theme, NULL);
    /* The X11 defaults may name Yaru even on the minimal Ubuntu image. */
    if (g_strcmp0(theme, "Yaru") == 0 || g_strcmp0(theme, "Yaru-dark") == 0) {
        const char *variant = dark ? "Yaru-dark" : "Yaru";
        const char *stylesheet = dark ? "/usr/share/themes/Yaru-dark/gtk-3.0/gtk.css"
                                      : "/usr/share/themes/Yaru/gtk-3.0/gtk.css";
        if (!g_file_test(stylesheet, G_FILE_TEST_IS_REGULAR))
            variant = dark ? "Adwaita-dark" : "Adwaita";
        g_object_set(settings, "gtk-theme-name", variant, NULL);
    } else if (!theme || g_str_equal(theme, "Default") ||
               g_str_equal(theme, "Adwaita") || g_str_equal(theme, "Adwaita-dark")) {
        g_object_set(settings, "gtk-theme-name", dark ? "Adwaita-dark" : "Adwaita", NULL);
    }
    g_object_set(settings, "gtk-application-prefer-dark-theme", dark, NULL);

    GtkCssProvider *caption = g_object_get_data(G_OBJECT(screen), "asl-caption-css");
    gtk_css_provider_load_from_data(caption,
        dark ? "@define-color asl_caption_bg #1c1c1e;" : "@define-color asl_caption_bg #f2f2f2;",
        -1, NULL);
    g_free(theme);
    g_free(scheme);
}

static void scheme_changed(GFileMonitor *monitor, GFile *file, GFile *other,
                           GFileMonitorEvent event, GdkScreen *screen)
{
    apply_color_scheme(screen);
}

G_MODULE_EXPORT void gtk_module_init(gint *argc, gchar ***argv) {}

G_MODULE_EXPORT void gtk_module_display_init(GdkDisplay *display)
{
    GdkScreen *screen = gdk_display_get_default_screen(display);
    const char *session_dpi = g_getenv("ASL_X11_DPI");
    if (session_dpi) {
        char *end;
        gint64 dpi = g_ascii_strtoll(session_dpi, &end, 10);
        if (*end == '\0' && dpi > 0 && dpi <= G_MAXINT / 1024)
            g_object_set(gtk_settings_get_for_screen(screen), "gtk-xft-dpi", (gint)dpi * 1024, NULL);
    }

    GFile *file = g_file_new_for_path(scheme_path);
    GFileMonitor *monitor = g_file_monitor_file(file, G_FILE_MONITOR_WATCH_MOVES, NULL, NULL);
    g_object_unref(file);
    if (!monitor)
        return;

    GtkCssProvider *caption = gtk_css_provider_new();
    g_object_set_data_full(G_OBJECT(screen), "asl-caption-css", caption, g_object_unref);
    gtk_style_context_add_provider_for_screen(screen, GTK_STYLE_PROVIDER(caption),
                                              GTK_STYLE_PROVIDER_PRIORITY_USER + 1);
    g_signal_connect_object(monitor, "changed", G_CALLBACK(scheme_changed), screen, 0);
    g_object_set_data_full(G_OBJECT(screen), "asl-color-scheme", monitor, g_object_unref);
    apply_color_scheme(screen);
}
