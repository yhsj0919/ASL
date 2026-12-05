package dev.asl.runtime

import android.app.ActivityManager
import android.content.Context
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import java.io.File
import java.util.Locale

object TerminalWelcome {
    const val guestPath = "/etc/asl-terminal.rc"

    fun prepare(context: Context, root: File): Map<String, String> {
        context.assets.open("runtime/terminal.rc").use { input ->
            File(root, guestPath.removePrefix("/")).outputStream().use { input.copyTo(it) }
        }
        val memory = ActivityManager.MemoryInfo().also {
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)
        }
        return mapOf(
            "ASL_HOST_DEVICE" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "ASL_HOST_ANDROID" to "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "ASL_HOST_CPU" to "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL} / ${Runtime.getRuntime().availableProcessors()} logical CPUs",
            "ASL_HOST_MEMORY" to String.format(Locale.ROOT, "%.1f GiB", memory.totalMem / 1073741824.0),
            "ASL_HOST_GPU" to (renderer() ?: "Unavailable"),
        )
    }

    private fun renderer(): String? {
        val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
        if (display == EGL_NO_DISPLAY || !eglInitialize(display, null, 0, null, 0)) return null
        try {
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val filter = intArrayOf(EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_NONE)
            if (!eglChooseConfig(display, filter, 0, configs, 0, 1, count, 0) || count[0] == 0) return null
            val config = configs[0] ?: return null
            val context = eglCreateContext(display, config, EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE), 0)
            if (context == EGL_NO_CONTEXT) return null
            try {
                val surface = eglCreatePbufferSurface(display, config, intArrayOf(EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE), 0)
                if (surface == EGL_NO_SURFACE) return null
                try {
                    if (!eglMakeCurrent(display, surface, surface, context)) return null
                    return GLES20.glGetString(GLES20.GL_RENDERER)?.takeIf { it.isNotBlank() }
                } finally {
                    eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
                    eglDestroySurface(display, surface)
                }
            } finally {
                eglDestroyContext(display, context)
            }
        } finally {
            eglTerminate(display)
        }
    }
}
