CC ?= cc
CFLAGS ?= -O2
CPPFLAGS += $(shell pkg-config --cflags libva libdrm)
sources = va_driver.c va_h264.c bitstream.c h264_bitstream.c hevc_bitstream.c va_export.c decode_client.c

asl_drv_video.so: $(sources) $(wildcard *.h) va_required.inc
	$(CC) $(CPPFLAGS) $(CFLAGS) -Wall -Wextra -fPIC -shared $(LDFLAGS) $(sources) -ldl -o $@

# Point to the configured FFmpeg source tree matching the guest libavcodec ABI.
FFMPEG_HEADERS ?= /usr/include/aarch64-linux-gnu
libasl-vvc-bridge.so: vvc_bridge.c
	$(CC) -I$(FFMPEG_HEADERS) $(CFLAGS) -Wall -Wextra -Werror -fPIC -shared \
		$(LDFLAGS) -Wl,-z,defs $< -pthread -ldl -o $@
