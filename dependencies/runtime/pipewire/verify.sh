#!/bin/bash
set -uo pipefail
set -e
export LC_ALL=C
work=$(mktemp -d)
cd "$work"
unset PIPEWIRE_CONFIG_DIR PIPEWIRE_MODULE_DIR SPA_PLUGIN_DIR
export XDG_RUNTIME_DIR=$PWD/run PIPEWIRE_RUNTIME_DIR=$PWD/run PIPEWIRE_REMOTE=pipewire-0
mkdir -p -m700 "$XDG_RUNTIME_DIR"
export GST_REGISTRY=$PWD/registry-system.bin
unset GST_PLUGIN_PATH_1_0
pipewire --version
printf 'Logs in %s\n' "$work"
ldd /opt/asl-camera/libasl-camera-v4l2.so|grep libpipewire
gst-inspect-1.0 pipewiresink 2>gst.log|grep -E 'Version|Filename'
pipewire >pw.log 2>&1 & daemon=$!
trap 'kill ${pub:-} ${wp:-} "$daemon" 2>/dev/null || true; wait || true; rm -f -- "$work/full.raw"' EXIT
sleep .5
wireplumber >wp.log 2>&1 & wp=$!
sleep 1
gst-launch-1.0 -q videotestsrc is-live=true pattern=red ! video/x-raw,format=YUY2,width=320,height=240,framerate=10/1 ! pipewiresink mode=provide sync=false use-bufferpool=true stream-properties='props,media.class=Video/Source,media.role=Camera,node.name=asl_camera,node.description=Android-Camera' >pub.log 2>&1 & pub=$!
sleep 1
pw-cli ls Node|grep asl_camera
timeout -k 1 6 gst-launch-1.0 -q pipewiresrc target-object=asl_camera num-buffers=12 ! video/x-raw,format=YUY2,width=320,height=240 ! filesink location=full.raw
python3 -c 'assert open("full.raw","rb").read() == bytes([81,90,81,240])*(320*240*12//2);print("12 frames OK")'
