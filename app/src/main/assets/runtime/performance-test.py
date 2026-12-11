"""ASL benchmark using the same OpenGL window path as Linux applications."""
import ctypes as c
import os
from pathlib import Path
import resource
import sys
import time

try:
    import gi

    gi.require_version("Gtk", "3.0")
    from gi.repository import GLib, Gtk
except (ImportError, ValueError) as error:
    raise SystemExit(f"性能测试缺少 GTK3 运行组件：{error}") from error

VERTEX = b"""#version 150
out vec2 uv;
void main() {
    vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    uv = p;
    gl_Position = vec4(2.0 * p - 1.0, 0.0, 1.0);
}"""
FRAGMENT = b"""#version 150
in vec2 uv;
out vec4 color;
uniform vec2 extent;
uniform float elapsed;

float boxes(vec3 p) {
    float angle = elapsed * 0.65 + p.y * 0.25;
    p.xz = mat2(cos(angle), -sin(angle), sin(angle), cos(angle)) * p.xz;
    vec3 q = abs(p) - vec3(0.67, 0.57, 0.67);
    return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0);
}

void main() {
    vec2 p = (uv - 0.5) * vec2(extent.x / extent.y, 1.0);
    vec3 ray = normalize(vec3(p, -1.35));
    vec3 origin = vec3(0.0, 0.0, 3.3);
    vec3 shade = mix(vec3(0.045, 0.07, 0.13), vec3(0.13, 0.20, 0.30), uv.y);
    float t = 0.0;
    for (int i = 0; i < 32 && t < 6.0; i++) {
        vec3 point = origin + ray * t;
        float distance = boxes(point);
        if (distance < 0.002) {
            vec2 d = vec2(0.003, 0.0);
            vec3 normal = normalize(vec3(
                boxes(point + d.xyy) - boxes(point - d.xyy),
                boxes(point + d.yxy) - boxes(point - d.yxy),
                boxes(point + d.yyx) - boxes(point - d.yyx)));
            float light = max(0.0, dot(normal, normalize(vec3(-0.5, 0.8, 0.7))));
            vec3 tint = mix(vec3(0.15, 0.45, 0.95), vec3(0.32, 0.85, 0.73),
                           0.5 + 0.5 * sin(point.y * 4.0));
            shade = tint * (0.28 + 0.72 * light);
            break;
        }
        t += distance;
    }
    color = vec4(shade, 1.0);
}"""


def bind(gl, name, result, *arguments):
    function = getattr(gl, "gl" + name)
    function.restype = result
    function.argtypes = arguments
    return function


class Scene:
    def __init__(self, use_es):
        gl = c.CDLL("libGLESv2.so.2" if use_es else "libGL.so.1")
        uint, integer, floating = c.c_uint, c.c_int, c.c_float
        self.gl = gl
        get_string = bind(gl, "GetString", c.c_char_p, uint)
        renderer = get_string(0x1F01)
        if renderer is None:
            raise RuntimeError("无法读取当前 GL 渲染器")
        self.renderer = renderer.decode(errors="replace")
        version = b"#version 300 es\nprecision highp float;" if use_es else b"#version 150"
        vertex, fragment = (shader.replace(b"#version 150", version, 1) for shader in (VERTEX, FRAGMENT))
        create_program = bind(gl, "CreateProgram", uint)
        attach = bind(gl, "AttachShader", None, uint, uint)
        delete_shader = bind(gl, "DeleteShader", None, uint)
        self.program = create_program()
        shaders = (self.shader(0x8B31, vertex), self.shader(0x8B30, fragment))
        for shader in shaders:
            attach(self.program, shader)
        bind(gl, "LinkProgram", None, uint)(self.program)
        self.check("Program", self.program, 0x8B82)
        for shader in shaders:
            delete_shader(shader)
        self.vao = uint()
        bind(gl, "GenVertexArrays", None, integer, c.POINTER(uint))(1, c.byref(self.vao))
        bind(gl, "BindVertexArray", None, uint)(self.vao)
        bind(gl, "UseProgram", None, uint)(self.program)
        uniform = bind(gl, "GetUniformLocation", integer, uint, c.c_char_p)
        self.extent = uniform(self.program, b"extent")
        self.elapsed = uniform(self.program, b"elapsed")
        self.uniform2 = bind(gl, "Uniform2f", None, integer, floating, floating)
        self.uniform1 = bind(gl, "Uniform1f", None, integer, floating)
        self.viewport = bind(gl, "Viewport", None, integer, integer, integer, integer)
        self.draw_arrays = bind(gl, "DrawArrays", None, uint, integer, integer)

    def shader(self, kind, source):
        uint = c.c_uint
        shader = bind(self.gl, "CreateShader", uint, uint)(kind)
        text = c.c_char_p(source)
        bind(self.gl, "ShaderSource", None, uint, c.c_int, c.POINTER(c.c_char_p), c.c_void_p)(
            shader, 1, c.byref(text), None
        )
        bind(self.gl, "CompileShader", None, uint)(shader)
        self.check("Shader", shader, 0x8B81)
        return shader

    def check(self, kind, object_id, property_id):
        status = c.c_int()
        bind(self.gl, f"Get{kind}iv", None, c.c_uint, c.c_uint, c.POINTER(c.c_int))(
            object_id, property_id, c.byref(status)
        )
        if not status.value:
            log = c.create_string_buffer(2048)
            bind(self.gl, f"Get{kind}InfoLog", None, c.c_uint, c.c_int, c.c_void_p, c.c_void_p)(
                object_id, len(log), None, log
            )
            raise RuntimeError(log.value.decode(errors="replace"))

    def render(self, width, height, elapsed):
        self.viewport(0, 0, width, height)
        self.uniform2(self.extent, width, height)
        self.uniform1(self.elapsed, elapsed)
        self.draw_arrays(0x0004, 0, 3)

    def close(self):
        bind(self.gl, "DeleteVertexArrays", None, c.c_int, c.POINTER(c.c_uint))(1, c.byref(self.vao))
        bind(self.gl, "DeleteProgram", None, c.c_uint)(self.program)


def cpu_time():
    sample = resource.getrusage(resource.RUSAGE_SELF)
    return sample.ru_utime + sample.ru_stime


def resident_memory():
    with open("/proc/self/status", encoding="ascii") as status:
        for line in status:
            if line.startswith("VmRSS:"):
                return f"{int(line.split()[1]) / 1024:.0f} MiB"
    return "不可用"


def gpu_counter():
    for device in Path("/sys/class/devfreq").glob("*"):
        if any(prefix in device.name.lower() for prefix in ("mali", "gpu", "kgsl")):
            counter = device / "gpu_busy_percent"
            if os.access(counter, os.R_OK):
                return counter
    return None


class PerformanceWindow:
    def __init__(self):
        self.window = Gtk.Window(title="ASL 性能测试")
        self.window.set_default_size(960, 640)
        self.window.connect("destroy", self.close)
        self.scene = None
        self.frames = 0
        self.started = self.last_update = time.monotonic()
        self.last_cpu = cpu_time()
        self.extent = (0, 0)
        self.counter = gpu_counter()

        self.panel = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        self.use_es = os.environ.get("GDK_GL") == "gles"

        self.device = Gtk.Label(label="正在初始化 OpenGL…", xalign=0)
        self.metrics = Gtk.Label(label="等待第一帧…", xalign=0)
        self.device.set_line_wrap(True)
        self.metrics.set_line_wrap(True)
        details = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        details.set_border_width(12)
        details.pack_start(self.device, False, False, 0)
        details.pack_start(self.metrics, False, False, 0)
        self.panel.pack_end(details, False, False, 0)
        self.window.add(self.panel)
        self.area = Gtk.GLArea()
        self.area.set_use_es(self.use_es)
        self.area.set_required_version(3, 0 if self.use_es else 2)
        self.area.set_auto_render(False)
        self.area.connect("realize", self.realize)
        self.area.connect("unrealize", self.unrealize)
        self.area.connect("render", self.render)
        self.area.add_tick_callback(self.tick)
        self.panel.pack_start(self.area, True, True, 0)
        self.window.show_all()
        self.sample = GLib.timeout_add(1000, self.update)

    def initialization_failed(self, error):
        api = "OpenGL ES" if self.use_es else "OpenGL"
        print(f"ASL benchmark {api} initialization failed: {error}", flush=True)
        if not self.use_es and os.environ.get("GDK_GL") != "gles":
            # GTK chooses its GL profile when it opens the display connection.
            print("ASL benchmark retrying OpenGL ES", flush=True)
            os.execve(sys.executable, [sys.executable, *sys.argv], {**os.environ, "GDK_GL": "gles"})
        self.device.set_text(f"无法初始化 {api}：{error}")
        self.metrics.set_text("此后端未完成测试。")

    def realize(self, area):
        area.make_current()
        error = area.get_error()
        if error:
            self.initialization_failed(error.message)
            return
        try:
            self.use_es = area.get_context().get_use_es()
            self.scene = Scene(self.use_es)
        except (OSError, RuntimeError, AttributeError) as error:
            self.initialization_failed(error)
            return
        selected = os.environ.get("ASL_SELECTED_GPU_BACKEND", "未知")
        name = self.scene.renderer
        software = selected == "software" or any(
            item in name.lower() for item in ("llvmpipe", "lavapipe", "softpipe", "swiftshader", "swrast")
        )
        mode = "软件渲染" if software else "硬件渲染"
        api = "OpenGL ES" if self.use_es else "OpenGL"
        self.device.set_text(f"{mode}  ·  {selected}\n{api}  ·  {name}")
        print(f"ASL benchmark renderer={name} backend={selected} api={api}", flush=True)

    def tick(self, area, clock, *_):
        if self.scene:
            area.queue_render()
        return True

    def render(self, area, context):
        if not self.scene:
            return False
        scale = area.get_scale_factor()
        width = max(1, area.get_allocated_width() * scale)
        height = max(1, area.get_allocated_height() * scale)
        self.extent = (width, height)
        self.scene.render(width, height, time.monotonic() - self.started)
        self.frames += 1
        return True

    def update(self):
        if not self.scene:
            return True
        now, cpu = time.monotonic(), cpu_time()
        duration = now - self.last_update
        fps = self.frames / duration
        load = (cpu - self.last_cpu) * 100 / duration
        self.last_update, self.last_cpu, self.frames = now, cpu, 0
        width, height = self.extent
        gpu = "设备未提供"
        if self.counter:
            try:
                busy = int(self.counter.read_text().strip().rstrip("%"))
                if 0 <= busy <= 100:
                    gpu = f"{busy}%（整机）"
            except (OSError, ValueError):
                self.counter = None
        rss = resident_memory()
        self.metrics.set_text(
            f"场景帧率 {fps:.1f} FPS  ·  {width} × {height}\n"
            f"测试进程 CPU {load:.1f}%（单核为 100%）  ·  内存 {rss}  ·  GPU 占用 {gpu}"
        )
        print(f"ASL benchmark fps={fps:.1f} size={width}x{height} cpu={load:.1f}% rss={rss}", flush=True)
        return True

    def unrealize(self, area):
        if self.scene:
            area.make_current()
            if not area.get_error():
                self.scene.close()
            self.scene = None

    def close(self, *_):
        GLib.source_remove(self.sample)
        Gtk.main_quit()


PerformanceWindow()
Gtk.main()
