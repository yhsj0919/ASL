import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;

// Hold one idle Android GLES context for the lifetime of the native benchmark.
public final class IdleContext {
    public static void main(String[] args) {
        EGLDisplay display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] count = new int[1];
        EGLConfig[] configs = new EGLConfig[1];
        int[] attrs = {EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_NONE};
        if (!EGL14.eglInitialize(display, null, 0, null, 0) ||
                !EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) || count[0] == 0)
            throw new IllegalStateException("EGL setup");
        EGLContext context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        EGLSurface surface = EGL14.eglCreatePbufferSurface(display, configs[0],
                new int[]{EGL14.EGL_WIDTH, 16, EGL14.EGL_HEIGHT, 16, EGL14.EGL_NONE}, 0);
        if (!EGL14.eglMakeCurrent(display, surface, surface, context))
            throw new IllegalStateException("eglMakeCurrent");
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        GLES20.glFinish();
        System.out.println("Idle EGL " + GLES20.glGetString(GLES20.GL_RENDERER));
        BorrowEncode.main(args);
    }
}
