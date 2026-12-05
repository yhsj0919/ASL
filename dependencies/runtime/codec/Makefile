CC ?= cc
CFLAGS ?= -O2
CPPFLAGS += $(shell pkg-config --cflags libva libdrm)
sources = va_driver.c va_h264.c bitstream.c h264_bitstream.c hevc_bitstream.c va_export.c decode_client.c

asl_drv_video.so: $(sources) $(wildcard *.h) va_required.inc
	$(CC) $(CPPFLAGS) $(CFLAGS) -Wall -Wextra -fPIC -shared $(LDFLAGS) $(sources) -o $@
