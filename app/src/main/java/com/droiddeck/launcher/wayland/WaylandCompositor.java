package com.droiddeck.launcher.wayland;

import android.view.Surface;
import java.nio.charset.StandardCharsets;

public final class WaylandCompositor {
    public static void load(String path) { System.load(path); }
    private WaylandCompositor() {}

    public static native void nativeStartWithSurface(Surface surface, String runtime, String driver, String library, String nativeLibDir, boolean fallback);
    public static native void nativeSetSurface(Surface surface);
    public static native void nativeResizeOutput(int width, int height);
    public static native void nativeSetSessionDpi(int dpi);
    public static native void nativeSetOutputRefreshRate(float hz);
    public static native void nativeSetRenderOnCommit(boolean enabled);
    public static native void nativeSetZeroCopy(boolean enabled);
    public static native void nativeSetHdrRequest(int mode, String source, boolean dxvkHdr, boolean zeroCopyForced);
    public static native void nativeSetHdrDisplay(int displayId, String name, String formats, boolean hdr10,
            float maxLuminance, float maxAverageLuminance, float minLuminance,
            boolean hdrSdrRatioAvailable, float hdrSdrRatio, int apiLevel);
    public static native void nativeSetHdrOutput(boolean enabled);
    public static native void nativeSetWideColorOutput(boolean enabled);
    public static native void nativeVsync(long nanos);
    public static native void nativeSetCursorComposite(boolean enabled);
    public static native void nativeSendPointer(int action, int x, int y);
    public static native void nativeSendSceneInput(int type, int first, int second);
    public static native void nativeSendKey(int key, int pressed);
    public static native void nativeCloseFocusedToplevel();

    public static native boolean nativeHasMappedToplevels();
    public static native long[] nativeHostIds();
    public static native boolean nativeHostNeedsControls(long id);
    public static native boolean nativeHostIsDialog(long id);
    public static native boolean nativeHostPresented(long id);
    public static native long nativeHostSize(long id, boolean minimum);
    public static native byte[] nativeHostTitle(long id);
    public static native void nativeHostWindow(long id, Surface surface, int width, int height);
    public static native void nativeHostInput(long id, int type, int a, int b, int c);
    public static native boolean nativeCloseToplevel(long id);

    public static native boolean nativeRequestStop();
    public static native void nativeFinish();

    // Callback signatures required by the reused native library.
    private static void onFirstFramePresented() {}
    private static void onGameSurface(String title, String appId) {}
    private static void onGameFrame() {}
    private static void onCompositorFrame() {}
    private static void onGameProgram(int pid, String name) {}
    private static void onPointerLock(boolean locked, int x, int y) {}
    public interface ClipboardListener { void onText(String text); }
    private static volatile ClipboardListener clipboardListener;
    public static void setClipboardListener(ClipboardListener listener) { clipboardListener = listener; }
    public static void setClipboardText(String text) { nativeSetClipboardText(text.getBytes(StandardCharsets.UTF_8)); }
    private static native void nativeSetClipboardText(byte[] utf8);

    private static void onClipboardText(byte[] utf8) {
        ClipboardListener listener = clipboardListener;
        if (listener != null && utf8 != null) listener.onText(new String(utf8, StandardCharsets.UTF_8));
    }
    public interface TextFocusListener {
        void onTextFocus(boolean active, int x, int y, int width, int height);
    }

    private static volatile TextFocusListener textFocusListener;
    private static volatile Runnable minimizeListener;
    private static volatile java.util.function.Consumer<Boolean> serverFrameListener;

    public static void setServerFrameListener(java.util.function.Consumer<Boolean> listener) {
        serverFrameListener = listener;
    }

    private static void onServerFrame(boolean visible) {
        var listener = serverFrameListener;
        if (listener != null) listener.accept(visible);
    }

    public static void setMinimizeListener(Runnable listener) { minimizeListener = listener; }

    private static void onMinimizeRequested() {
        Runnable listener = minimizeListener;
        if (listener != null) listener.run();
    }

    public static void setTextFocusListener(TextFocusListener listener) {
        textFocusListener = listener;
    }

    public static void commitText(String text) {
        nativeTextInputCommit(text.getBytes(StandardCharsets.UTF_8));
    }

    public static void preeditText(String text) {
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        nativeTextInputPreedit(utf8, utf8.length, utf8.length);
    }

    private static native void nativeTextInputCommit(byte[] utf8);
    private static native void nativeTextInputPreedit(byte[] utf8, int cursorBegin, int cursorEnd);

    private static void onTextInput(boolean active, String text, int a, int b, int c, int d) {
        TextFocusListener listener = textFocusListener;
        if (listener != null) listener.onTextFocus(active, a, b, c, d);
    }
    private static void onOverlayPlanes(int count) {}
    private static void onRefreshTarget(int hz, int fps) {}
    private static void onContentRate(int fps) {}
}
