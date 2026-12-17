package dev.asl.codec;

import android.hardware.HardwareBuffer;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import java.nio.ByteBuffer;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

final class BorrowedEncoder extends MediaCodec.Callback {
    private final HandlerThread thread = new HandlerThread("ASL-encode");
    private final LinkedBlockingQueue<Integer> available = new LinkedBlockingQueue<>();
    private final MediaCodec codec;
    private RuntimeException error;
    private byte[] header = new byte[0];

    BorrowedEncoder(String name, int width, int height, int profile, int bitrate, float fps,
                    float interval, boolean hevc, boolean vbr, int notification) throws Exception {
        this.notification = notification;
        if (Looper.myLooper() == null) Looper.prepare();
        MediaFormat f = MediaFormat.createVideoFormat(hevc ? "video/hevc" : "video/avc", width, height);
        f.setInteger("color-format", hevc && profile == 2 ?
            android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP010 :
            android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        if (profile > 0) f.setInteger("profile", profile);
        // The VA bridge currently delivers limited-range SDR YUV, with no gralloc dataspace.
        f.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709);
        f.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO);
        f.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED);
        f.setInteger("bitrate", bitrate);
        f.setInteger("bitrate-mode", vbr ? 1 : 2);
        f.setFloat("frame-rate", fps);
        f.setFloat("operating-rate", fps);
        f.setInteger("max-bframes", 0);
        f.setFloat("i-frame-interval", interval);
        f.setInteger("priority", 0);
        f.setInteger("latency", 1);
        codec = MediaCodec.createByCodecName(name);
        try {
            thread.start();
            codec.setCallback(this, new Handler(thread.getLooper()));
            codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE |
                MediaCodec.CONFIGURE_FLAG_USE_BLOCK_MODEL);
            codec.start();
        } catch (RuntimeException ex) {
            close();
            throw ex;
        }
    }

    // Callbacks run on one Handler. Never return a slot to the producer until
    // its own output has also been released, even if the input arrives first.
    private static final class Frame {
        final int slot;
        final long pts;
        final ByteBuffer target;
        final boolean trace;
        long entered, acquired, start, submitted, returned, output;
        int result;
        Frame(int slot, long pts, ByteBuffer target, boolean trace) {
            this.slot = slot;
            this.pts = pts;
            this.target = target;
            this.trace = trace;
        }
    }
    private final java.util.ArrayDeque<Frame> frames = new java.util.ArrayDeque<>();
    private final int notification;
    private static native void notifyResult(int fd, int size);

    @Override public synchronized void onInputBufferAvailable(MediaCodec c, int i) {
        for (Frame frame : frames) {
            if (frame.slot == i) {
                frame.returned = System.nanoTime();
                publishReady();
                return;
            }
        }
        available.add(i);
    }
    @Override public void onOutputFormatChanged(MediaCodec c, MediaFormat f) {}
    @Override public void onError(MediaCodec c, MediaCodec.CodecException e) { fail(e); }
    private synchronized void fail(RuntimeException e) {
        if (error == null) {
            error = e;
            notifyResult(notification, 0);
        }
    }
    private void publishReady() {
        while (!frames.isEmpty()) {
            Frame f = frames.peekFirst();
            if (f.returned == 0 || f.result == 0) return;
            frames.removeFirst();
            if (f.trace) android.util.Log.i("ASL-VENC", "pts=" + f.pts + " entered=" + f.entered +
                " acquired=" + f.acquired + " start=" + f.start +
                " submitted=" + f.submitted + " output=" + f.output + " returned=" + f.returned +
                " done=" + System.nanoTime());
            available.add(f.slot);
            notifyResult(notification, f.result);
        }
    }

    @Override public synchronized void onOutputBufferAvailable(MediaCodec c, int index, MediaCodec.BufferInfo b) {
        try {
            try {
                if (b.size == 0) return;
                MediaCodec.LinearBlock block = c.getOutputFrame(index).getLinearBlock();
                try {
                    ByteBuffer data = block.map();
                    data.position(b.offset).limit(b.offset + b.size);
                    if ((b.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        header = new byte[b.size];
                        data.get(header);
                        return;
                    }
                    Frame frame = null;
                    for (Frame f : frames)
                        if (f.pts == b.presentationTimeUs && f.result == 0) { frame = f; break; }
                    if (frame == null) throw new IllegalStateException("unexpected encoded timestamp");
                    if (frame.trace) frame.output = System.nanoTime();
                    ByteBuffer dst = frame.target;
                    boolean key = (b.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
                    if (key && !data.duplicate().limit(b.offset + Math.min(header.length,b.size))
                            .equals(ByteBuffer.wrap(header))) dst.put(header);
                    dst.put(data);
                    frame.result = key ? dst.position() : -dst.position();
                } finally { block.recycle(); }
            } finally { c.releaseOutputBuffer(index, false); }
            publishReady();
        } catch (RuntimeException ex) { fail(ex); }
    }

    void encode(HardwareBuffer buffer, long pts, boolean key, ByteBuffer output, boolean trace) throws Exception {
        long entered = trace ? System.nanoTime() : 0;
        Integer slot = available.poll(1, TimeUnit.SECONDS);
        long acquired = trace ? System.nanoTime() : 0;
        if (slot == null) throw new IllegalStateException("encoder input timeout");
        synchronized (this) {
            if (error != null) throw error;
            if (key) {
                Bundle params = new Bundle();
                params.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
                codec.setParameters(params);
            }
            Frame frame = new Frame(slot, pts, output, trace);
            frames.addLast(frame);
            if (trace) {
                frame.entered = entered;
                frame.acquired = acquired;
                frame.start = System.nanoTime();
            }
            codec.getQueueRequest(slot).setHardwareBuffer(buffer).setPresentationTimeUs(pts).queue();
            if (trace) frame.submitted = System.nanoTime();
        }
    }

    void close() {
        try { codec.release(); }
        finally {
            thread.quitSafely();
            boolean interrupted = false;
            while (thread.isAlive()) {
                try { thread.join(); } catch (InterruptedException ex) { interrupted = true; }
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
