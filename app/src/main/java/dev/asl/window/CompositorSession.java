package dev.asl.window;

import android.content.Context;
import android.view.Surface;
import com.droiddeck.launcher.wayland.WaylandCompositor.ClipboardListener;
import com.droiddeck.launcher.wayland.WaylandCompositor.TextFocusListener;
import dalvik.system.PathClassLoader;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Owns one copy of the upstream compositor's native state and JNI callbacks. */
public final class CompositorSession implements AutoCloseable {
    private static final String BRIDGE = "com.droiddeck.launcher.wayland.WaylandCompositor";
    private final Class<?> bridge;
    private final MethodHandle vsync;
    private boolean closed;

    public CompositorSession(Context context) {
        var info = context.getApplicationInfo();
        try {
            File library = File.createTempFile("asl-compositor-", ".so", context.getCodeCacheDir());
            try {
                Files.copy(new File(info.nativeLibraryDir, "libdroiddeckwayland.so").toPath(),
                        library.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                if (!library.setReadOnly()) throw new IOException("Could not protect compositor library");
                ClassLoader loader = new PathClassLoader(info.sourceDir, info.nativeLibraryDir,
                        CompositorSession.class.getClassLoader()) {
                    @Override protected Class<?> loadClass(String name, boolean resolve)
                            throws ClassNotFoundException {
                        if (!name.equals(BRIDGE)) return super.loadClass(name, resolve);
                        synchronized (this) {
                            Class<?> type = findLoadedClass(name);
                            if (type == null) type = findClass(name);
                            if (resolve) resolveClass(type);
                            return type;
                        }
                    }
                };
                bridge = Class.forName(BRIDGE, true, loader);
                bridge.getMethod("load", String.class).invoke(null, library.getAbsolutePath());
                // Resolve the JNI target in this session's class loader once.
                vsync = MethodHandles.publicLookup().findStatic(bridge, "nativeVsync",
                        MethodType.methodType(void.class, long.class));
            } finally {
                Files.deleteIfExists(library.toPath());
            }
        } catch (IOException | ReflectiveOperationException e) {
            throw new IllegalStateException("Could not initialize window compositor", e);
        }
    }

    private Method method(String name, Class<?>... signature) {
        try {
            return bridge.getMethod(name, signature);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(name, e);
        }
    }

    private synchronized Object call(Method method, Object... values) {
        if (closed) return null;
        try {
            return method.invoke(null, values);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(method.getName(), e);
        }
    }

    public void nativeStartWithSurface(Surface surface, String runtime, String driver, String library, String nativeLibDir, boolean fallback) {
        call(method("nativeStartWithSurface", Surface.class, String.class, String.class, String.class, String.class, boolean.class), surface, runtime, driver, library, nativeLibDir, fallback);
    }

    public void nativeSetSurface(Surface surface) {
        call(method("nativeSetSurface", Surface.class), surface);
    }

    public void nativeResizeOutput(int width, int height) {
        call(method("nativeResizeOutput", int.class, int.class), width, height);
    }

    public void nativeSetSessionDpi(int dpi) {
        call(method("nativeSetSessionDpi", int.class), dpi);
    }

    public void nativeSetOutputRefreshRate(float hz) {
        call(method("nativeSetOutputRefreshRate", float.class), hz);
    }

    public void configureDesktopHdr(android.view.Display display) {
        var hdr = display.getHdrCapabilities();
        var types = hdr.getSupportedHdrTypes();
        boolean hdr10 = java.util.Arrays.stream(types).anyMatch(
                type -> type == android.view.Display.HdrCapabilities.HDR_TYPE_HDR10);
        boolean ratioAvailable = display.isHdrSdrRatioAvailable();
        call(method("nativeSetHdrDisplay", int.class, String.class, String.class, boolean.class,
                        float.class, float.class, float.class, boolean.class, float.class, int.class),
                display.getDisplayId(), display.getName(), java.util.Arrays.toString(types), hdr10,
                hdr.getDesiredMaxLuminance(), hdr.getDesiredMaxAverageLuminance(), hdr.getDesiredMinLuminance(),
                ratioAvailable, ratioAvailable ? display.getHdrSdrRatio() : 1f, android.os.Build.VERSION.SDK_INT);
        call(method("nativeSetHdrRequest", int.class, String.class, boolean.class, boolean.class),
                hdr10 ? 1 : 0, "Android desktop display", false, false);
        call(method("nativeSetHdrOutput", boolean.class), hdr10);
        call(method("nativeSetWideColorOutput", boolean.class), display.isWideColorGamut());
    }

    public void nativeSetZeroCopy(boolean enabled) {
        call(method("nativeSetZeroCopy", boolean.class), enabled);
    }

    public void nativeSetRenderOnCommit(boolean enabled) {
        call(method("nativeSetRenderOnCommit", boolean.class), enabled);
    }

    public synchronized void nativeVsync(long nanos) {
        if (closed) return;
        try {
            vsync.invokeExact(nanos);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("nativeVsync", e);
        }
    }

    public void nativeSetCursorComposite(boolean enabled) {
        call(method("nativeSetCursorComposite", boolean.class), enabled);
    }

    public void nativeSendPointer(int action, int x, int y) {
        call(method("nativeSendPointer", int.class, int.class, int.class), action, x, y);
    }

    public void nativeSendSceneInput(int type, int first, int second) {
        call(method("nativeSendSceneInput", int.class, int.class, int.class), type, first, second);
    }

    public void nativeSendKey(int key, int pressed) {
        call(method("nativeSendKey", int.class, int.class), key, pressed);
    }

    public boolean nativeHostPresented(long id) {
        return Boolean.TRUE.equals(call(method("nativeHostPresented", long.class), id));
    }

    public long nativeHostSize(long id, boolean minimum) {
        Object size = call(method("nativeHostSize", long.class, boolean.class), id, minimum);
        return size instanceof Long ? (Long) size : 0L;
    }

    public boolean nativeHostIsDialog(long id) {
        return Boolean.TRUE.equals(call(method("nativeHostIsDialog", long.class), id));
    }

    public boolean nativeHostNeedsControls(long id) {
        return Boolean.TRUE.equals(call(method("nativeHostNeedsControls", long.class), id));
    }

    public String nativeHostTitle(long id) {
        byte[] value = (byte[]) call(method("nativeHostTitle", long.class), id);
        return value != null ? new String(value, java.nio.charset.StandardCharsets.UTF_8) : "";
    }

    public boolean nativeHasMappedToplevels() {
        return Boolean.TRUE.equals(call(method("nativeHasMappedToplevels")));
    }

    public long[] nativeHostIds() {
        long[] ids = (long[]) call(method("nativeHostIds"));
        return ids != null ? ids : new long[0];
    }

    public void nativeHostWindow(long id, android.view.Surface surface, int width, int height) {
        call(method("nativeHostWindow", long.class, android.view.Surface.class, int.class, int.class),
                id, surface, width, height);
    }

    public void nativeHostInput(long id, int type, int a, int b, int c) {
        call(method("nativeHostInput", long.class, int.class, int.class, int.class, int.class),
                id, type, a, b, c);
    }

    public boolean nativeCloseToplevel(long id) {
        return Boolean.TRUE.equals(call(method("nativeCloseToplevel", long.class), id));
    }

    public void nativeCloseFocusedToplevel() {
        call(method("nativeCloseFocusedToplevel"));
    }

    public void setClipboardListener(ClipboardListener listener) {
        call(method("setClipboardListener", ClipboardListener.class), listener);
    }

    public void setClipboardText(String text) {
        call(method("setClipboardText", String.class), text);
    }

    public void setServerFrameListener(java.util.function.Consumer<Boolean> listener) {
        call(method("setServerFrameListener", java.util.function.Consumer.class), listener);
    }

    public void setMinimizeListener(Runnable listener) {
        call(method("setMinimizeListener", Runnable.class), listener);
    }

    public void setTextFocusListener(TextFocusListener listener) {
        call(method("setTextFocusListener", TextFocusListener.class), listener);
    }

    public void commitText(String text) {
        call(method("commitText", String.class), text);
    }

    public void preeditText(String text) {
        call(method("preeditText", String.class), text);
    }

    @Override public synchronized void close() {
        if (closed) return;
        Method finish = method("nativeFinish");
        if (!Boolean.TRUE.equals(call(method("nativeRequestStop")))) {
            android.util.Log.e("ASL", "Could not signal compositor shutdown");
        }
        closed = true;
        // Join off the UI thread. The Method keeps this session's JNI library
        // loaded until its final callback and native teardown have completed.
        new Thread(() -> {
            try {
                finish.invoke(null);
            } catch (ReflectiveOperationException e) {
                android.util.Log.e("ASL", "Could not finish compositor shutdown", e);
            }
        }, "asl-wl-finish").start();
    }
}
