import android.hardware.HardwareBuffer;
import android.media.*;
import java.util.*;
import java.time.Duration;

// Compare retention across flush and producer disconnect on one consumer.
public class DecoderPool {
    static native long pageNs(HardwareBuffer buffer, boolean tail);
    static boolean slow(HardwareBuffer b) {
        long[] first = new long[7], last = new long[7];
        for (int i = 0; i < first.length; i++) {
            first[i] = pageNs(b, false);
            last[i] = pageNs(b, true);
            if (first[i] < 0 || last[i] < 0) throw new IllegalStateException("map failed");
        }
        Arrays.sort(first);
        Arrays.sort(last);
        if (first[3] == 0 || last[3] == 0) throw new IllegalStateException("invalid median");
        return first[3] > 0 && last[3] >= 2 * first[3];
    }
    static ImageReader sink;
    static ImageWriter writer;
    static int limit;
    static Set<Long> run(MediaCodec codec, ImageReader reader, MediaExtractor source) throws Exception {
        Set<Long> pool = new HashSet<>();
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        source.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
        Map<Long, Boolean> costs = new HashMap<>();

        int frames = 0, high = 0, moved = 0;
        boolean eos = false;
        while (true) {
            int i = eos ? -1 : codec.dequeueInputBuffer(1000);
            if (i >= 0) {
                int size = source.readSampleData(codec.getInputBuffer(i), 0);
                eos = size < 0;
                codec.queueInputBuffer(i, 0, Math.max(0, size), eos ? 0 : source.getSampleTime(),
                        eos ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                if (!eos) source.advance();
            }
            i = codec.dequeueOutputBuffer(info, 1000);
            if (i < 0) continue;
            codec.releaseOutputBuffer(i, info.size > 0);
            if (info.size > 0) {
                Image image;
                long until = System.nanoTime() + 2000000000L;
                while ((image = reader.acquireNextImage()) == null) {
                    if (System.nanoTime() > until) throw new Exception("missing output");
                    Thread.sleep(1);
                }
                Image im = image;
                try (var fence = im.getFence()) {
                    if (fence.isValid() && !fence.await(Duration.ofSeconds(2))) throw new Exception("fence");
                    if (im.getTimestamp() != info.presentationTimeUs * 1000) throw new Exception("PTS");
                    try (HardwareBuffer b = im.getHardwareBuffer()) {
                        long id = b.getId();
                        pool.add(id);
                        boolean expensive = costs.computeIfAbsent(id, k -> slow(b));
                        if (expensive) {
                            if (expensive && frames >= 60) high++;
                            if (moved < limit) {
                                writer.queueInputImage(im);
                                try (Image dropped = sink.acquireNextImage()) {
                                    if (dropped == null) throw new Exception("missing transferred image");
                                    try (HardwareBuffer copy = dropped.getHardwareBuffer()) {
                                        if (copy.getId() != id) throw new Exception("identity");
                                    }
                                }
                                moved++;
                            }
                        }
                     }
                    frames++;
                } finally {
                    im.close();
                }
            }
            if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
        }
        if (frames != 360) throw new Exception("frames=" + frames);
        System.out.printf("high=%d/300 moved=%d ", high, moved);
        return pool;

    }
    public static void main(String[] args) throws Exception {
        System.load("/data/local/tmp/libpool101.so");
        MediaExtractor source = new MediaExtractor();
        try (ImageReader discard = ImageReader.newInstance(3840, 2160, android.graphics.ImageFormat.PRIVATE, 2, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE);
             ImageWriter out = ImageWriter.newInstance(discard.getSurface(), 2);
             ImageReader reader = ImageReader.newInstance(3840, 2160, android.graphics.ImageFormat.PRIVATE,
                8, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE)) {
            sink = discard;
            writer = out;
            source.setDataSource("/data/local/tmp/asl-3840x2160.mp4");
            source.selectTrack(0);
            MediaFormat format = source.getTrackFormat(0);
            Set<Long> prev = new HashSet<>();
            for (int session = 0; session < 3; session++) {
                MediaCodec codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
                try {
                    codec.configure(format, reader.getSurface(), null, 0);
                    codec.start();


                    for (int pass = 0; pass < 3; pass++) {

                        limit = pass == 1 ? 24 : 0;
                        if (pass > 0) codec.flush();
                        Set<Long> pool = run(codec, reader, source);
                        prev.retainAll(pool);
                        System.out.printf("%s session=%d pass=%d pool=%d retained=%d%n",
                                codec.getName(), session, pass, pool.size(), prev.size());
                        prev = pool;
                    }
                } finally { codec.release(); }
            }
        } finally { source.release(); }
        System.out.println("all resources closed");
        System.exit(0);
    }
}