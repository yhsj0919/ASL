import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import java.nio.ByteBuffer;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.zip.CRC32;

public final class MediaCodecDecodeProbe {
    public static void main(String[] files) {
        try {
            run(files);
            System.exit(0);
        } catch (Exception error) {
            error.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(String[] files) throws Exception {
        for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (info.isEncoder() || !info.isHardwareAccelerated() || info.isAlias()) continue;
            for (String mime : info.getSupportedTypes()) {
                if (!mime.startsWith("video/")) continue;
                MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(mime);
                MediaCodecInfo.VideoCapabilities video = caps.getVideoCapabilities();
                System.out.printf("%s %s width=%s height=%s colors=%s%n", info.getName(), mime,
                        video.getSupportedWidths(), video.getSupportedHeights(), Arrays.toString(caps.colorFormats));
                for (MediaCodecInfo.CodecProfileLevel level : caps.profileLevels)
                    System.out.printf("  profile=%d level=%d%n", level.profile, level.level);
                for (int[] size : new int[][]{{1920,1080},{3840,2160},{7680,4320},{8192,4320}})
                    System.out.printf("  %dx%d at30=%s at60=%s%n", size[0], size[1],
                            video.areSizeAndRateSupported(size[0], size[1], 30),
                            video.areSizeAndRateSupported(size[0], size[1], 60));
            }
        }
        for (String argument : files) {
            boolean inBand = argument.startsWith("annexb:");
            String file = inBand ? argument.substring(7) : argument;
            boolean p010 = file.startsWith("p010:");
            decode(p010 ? file.substring(5) : file, p010, inBand);
        }
    }

    private static void decode(String file, boolean requireP010, boolean inBand) throws Exception {
        MediaExtractor input = new MediaExtractor();
        MediaCodec codec = null;
        boolean started = false;
        String dump = System.getenv("ASL_CODEC_RAW_OUTPUT");
        try (FileOutputStream raw = dump == null ? null : new FileOutputStream(dump)) {
            input.setDataSource(file);
            MediaFormat format = input.getTrackFormat(0);
            String mime = format.getString(MediaFormat.KEY_MIME);
            input.selectTrack(0);
            String name = null;
            for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (!info.isEncoder() && info.isHardwareAccelerated() && !info.isAlias()
                        && Arrays.asList(info.getSupportedTypes()).contains(mime)
                        && info.getCapabilitiesForType(mime).isFormatSupported(format)) {
                    name = info.getName();
                    break;
                }
            }
            if (name == null) throw new IllegalStateException("No hardware decoder: " + format);
            codec = MediaCodec.createByCodecName(name);
            if (requireP010) format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP010);
            ByteBuffer parameterSets = inBand ? format.getByteBuffer("csd-0") : null;
            if (inBand) {
                if (!mime.equals("video/hevc") || parameterSets == null)
                    throw new IllegalArgumentException("Expected HEVC with VPS/SPS/PPS");
                format.removeKey("csd-0");
            }
            codec.configure(format, null, null, 0);
            codec.start();
            started = true;
            ArrayList<Long> submitted = new ArrayList<>();
            ArrayList<Long> returned = new ArrayList<>();
            CRC32 checksum = new CRC32();
            MediaCodec.BufferInfo output = new MediaCodec.BufferInfo();
            boolean inputEos = false;
            boolean outputEos = false;
            long deadline = System.nanoTime() + 30_000_000_000L;
            while (!outputEos && System.nanoTime() < deadline) {
                int index = inputEos ? -1 : codec.dequeueInputBuffer(5_000);
                if (index >= 0) {
                    ByteBuffer packet = codec.getInputBuffer(index);
                    int prefix = parameterSets != null && submitted.isEmpty() ? parameterSets.remaining() : 0;
                    int size = input.readSampleData(packet, prefix);
                    if (size >= 0 && prefix != 0) {
                        packet.position(0);
                        packet.put(parameterSets.duplicate());
                        size += prefix;
                    }
                    if (size < 0) {
                        codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        inputEos = true;
                    } else {
                        long pts = input.getSampleTime();
                        codec.queueInputBuffer(index, 0, size, pts, 0);
                        submitted.add(pts);
                        input.advance();
                    }
                }
                index = codec.dequeueOutputBuffer(output, 5_000);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED)
                    System.out.println("OUTPUT " + codec.getOutputFormat());
                if (index >= 0) {
                    if (output.size > 0) {
                        ByteBuffer pixels = codec.getOutputBuffer(index);
                        byte[] chunk = new byte[pixels.remaining()];
                        pixels.get(chunk);
                        checksum.update(chunk);
                        if (raw != null) raw.write(chunk);
                        returned.add(output.presentationTimeUs);
                    }
                    outputEos = (output.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    codec.releaseOutputBuffer(index, false);
                }
            }
            Collections.sort(submitted);
            boolean p010 = codec.getOutputFormat().getInteger(MediaFormat.KEY_COLOR_FORMAT) == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP010;
            boolean ok = outputEos && !returned.isEmpty() && submitted.equals(returned) && (!requireP010 || p010);
            System.out.printf("%s codec=%s input=%d output=%d eos=%s orderedPts=%s crc32=%08x inputFormat=%s%n",
                    file, name, submitted.size(), returned.size(), outputEos, submitted.equals(returned),
                    checksum.getValue(), format);
            if (!ok) {
                ArrayList<Long> missing = new ArrayList<>(submitted);
                for (Long pts : returned) missing.remove(pts);
                System.err.println("Missing output PTS (us): " + missing);
                throw new IllegalStateException("Decode check failed: " + file);
            }
        } finally {
            if (codec != null) {
                if (started) codec.stop();
                codec.release();
            }
            input.release();
        }
    }
}
