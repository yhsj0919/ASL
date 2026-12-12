import json
import os
import socket
import subprocess
import time

os.chdir("/tmp/asl-av1-qa")
pid = subprocess.check_output(["pgrep", "-x", "plasmashell"], text=True).splitlines()[-1]
with open(f"/proc/{pid}/environ", "rb") as stream:
    session = dict(kv.decode().split("=", 1) for kv in stream.read().split(b"\0") if kv)
required = ("ASL_VVC_VA_MAIN10", "ASL_SELECTED_GPU_BACKEND", "DD_VENC_SOCKET",
            "LIBVA_DRIVER_NAME", "LIBVA_DRIVERS_PATH", "LD_PRELOAD",
            "LD_LIBRARY_PATH", "WAYLAND_DISPLAY", "DISPLAY", "XDG_RUNTIME_DIR")
assert all(key in session for key in required)
assert session["ASL_VVC_VA_MAIN10"] == "1"
backend = session["ASL_SELECTED_GPU_BACKEND"]
assert backend in ("manet", "malibridge")
assert "/opt/asl-codec/libasl-vvc-bridge.so" in session["LD_PRELOAD"]
env = dict(os.environ)
for key, value in session.items():
    if key in required or key.startswith(("ASL_", "VK_", "LIBGL_")) or key in (
        "GALLIUM_DRIVER", "MESA_LOADER_DRIVER_OVERRIDE", "XAUTHORITY", "VKBRIDGE_SOCKET", "VTEST_SOCKET_NAME",
        "__EGL_VENDOR_LIBRARY_FILENAMES",
    ):
        env[key] = value
env["ASL_VA_TRACE_RAW"] = "1"
for sample in ("SAO_A_3.mp4", "vvc-ltr-poc.mp4"):
    output = sample + ".installed-loop.md5"
    with open(sample + ".installed-ffmpeg.log", "wb") as log:
        subprocess.run([
            "ffmpeg", "-nostdin", "-y", "-v", "verbose", "-xerror", "-stream_loop", "1",
            "-hwaccel", "vaapi", "-hwaccel_device", "/dev/mali0",
            "-hwaccel_output_format", "vaapi", "-i", sample, "-an", "-fps_mode",
            "passthrough", "-vf", "hwdownload,format=p010le", "-f", "framemd5", output,
        ], env=env, stdout=log, stderr=subprocess.STDOUT, check=True, timeout=25)
    with open(output, "rb") as actual, open(sample + ".live-loop.sw.md5", "rb") as expected:
        result = actual.read()
        assert result == expected.read()
        print(sample, "FFmpeg frames", sum(not line.startswith(b"#") for line in result.splitlines()))

for sample in ("SAO_A_3.mp4", "vvc-ltr-poc.mp4"):
    path = "/tmp/asl-vvc-live-mpv.sock"
    with open(sample + ".installed-mpv.log", "wb") as log:
        process = subprocess.Popen([
            "mpv", "-v", "--no-config", "--hwdec-codecs=all", "--hwdec=vaapi",
            "--vaapi-device=/dev/mali0",
            "--vo=gpu", "--gpu-context=wayland", "--ao=null", "--pause",
            "--keep-open=yes", "--input-ipc-server=" + path, sample,
        ], env=env, stdout=log, stderr=subprocess.STDOUT)
        try:
            with socket.socket(socket.AF_UNIX) as client:
                for _ in range(80):
                    try:
                        client.connect(path)
                        break
                    except OSError:
                        if process.poll() is not None:
                            raise
                        time.sleep(.1)
                client.settimeout(8)
                with client.makefile("rwb") as channel:
                    def command(*args):
                        channel.write(json.dumps({"command": args, "request_id": 7}).encode()+b"\n")
                        channel.flush()
                        while True:
                            line = channel.readline()
                            if not line:
                                raise RuntimeError("mpv IPC closed")
                            message = json.loads(line)
                            if message.get("request_id") == 7:
                                return message
                    def wait_for(name, condition):
                        for _ in range(80):
                            got = command("get_property", name).get("data")
                            if condition(got):
                                return got
                            time.sleep(.075)
                        raise RuntimeError((name, got))
                    assert wait_for("hwdec-current", lambda value: value == "vaapi")
                    wait_for("time-pos", lambda value: value is not None)
                    for seconds in (.32, .10):
                        print(sample, command("seek", seconds, "absolute+exact"))
                        wait_for("seeking", lambda value: value is False)
                        pos = wait_for("time-pos", lambda value: value is not None and abs(value-seconds)<.07)
                        print("pos", pos, command("get_property", "hwdec-current"))
                        output = os.path.abspath(f"{sample}-{seconds}-installed-window.png")
                        print(command("screenshot-to-file", output, "window"))
                        # Give the Android capture harness a known, stable video frame.
                        capture_delay = float(os.environ.get("ASL_QA_CAPTURE_DELAY_S", "0"))
                        if capture_delay:
                            time.sleep(.4)
                            print("ASL_COLOR_READY", sample, seconds, pos, flush=True)
                            time.sleep(capture_delay)
                    command("set_property", "pause", False)
                    wait_for("eof-reached", lambda value: value is True)
                    print("EOF", sample, command("get_property", "hwdec-current"))
        finally:
            process.terminate()
            process.wait(timeout=8)