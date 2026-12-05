/* FFmpeg 8.0.1 ASL in-process seek and drain probe. */
#include <inttypes.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/hwcontext.h>
#include <libavutil/md5.h>
#include <libavutil/mem.h>

static enum AVPixelFormat prefer_vaapi(AVCodecContext *codec, const enum AVPixelFormat *formats)
{
    (void)codec;
    for (; *formats != AV_PIX_FMT_NONE; ++formats)
        if (*formats == AV_PIX_FMT_VAAPI)
            return *formats;
    return AV_PIX_FMT_NONE;
}

static int checksum(const AVFrame *frame, AVFrame *transfer, struct AVMD5 *md5, int phase,
                    int64_t first_pts, int *count)
{
    const AVFrame *pixels = frame;
    uint8_t digest[16];
    if (frame->pts < first_pts)
        return 0;
    if (frame->format == AV_PIX_FMT_VAAPI) {
        int ret = av_hwframe_transfer_data(transfer, frame, 0);
        if (ret < 0)
            return ret;
        pixels = transfer;
    }
    const int ten_bit = pixels->format == AV_PIX_FMT_P010LE ||
                        pixels->format == AV_PIX_FMT_YUV420P10LE;
    const int planar = pixels->format == AV_PIX_FMT_YUV420P ||
                       pixels->format == AV_PIX_FMT_YUV420P10LE;
    if (!ten_bit && !planar && pixels->format != AV_PIX_FMT_NV12)
        return AVERROR(ENOSYS);

    const int bytes = ten_bit ? 2 : 1;
    av_md5_init(md5);
    for (int plane = 0; plane < 2; ++plane) {
        for (int y = 0; y < pixels->height / (plane ? 2 : 1); ++y) {
            const uint8_t *row = pixels->data[plane] + y * pixels->linesize[plane];
            if (!planar || (!ten_bit && plane == 0)) {
                av_md5_update(md5, row, pixels->width * bytes);
                continue;
            }
            const uint8_t *v = plane ? pixels->data[2] + y * pixels->linesize[2] : NULL;
            const int channels = plane ? 2 : 1;
            for (int x = 0; x < pixels->width / channels; ++x) {
                const uint8_t *samples[] = {row + x * bytes, v ? v + x * bytes : NULL};
                for (int c = 0; c < channels; ++c) {
                    if (ten_bit) {
                        unsigned p010 = (samples[c][0] | (samples[c][1] << 8)) << 6;
                        const uint8_t le[] = {p010 & 255, (p010 >> 8) & 255};
                        av_md5_update(md5, le, 2);
                    } else {
                        av_md5_update(md5, samples[c], 1);
                    }
                }
            }
        }
    }
    av_md5_final(md5, digest);
    printf("%d %" PRId64 " ", phase, frame->pts);
    for (unsigned i = 0; i < sizeof(digest); ++i)
        printf("%02x", digest[i]);
    putchar('\n');
    ++*count;
    return 0;
}

static int decode_phase(AVFormatContext *format, AVCodecContext *codec, int stream,
                        int phase, int limit, int64_t first_pts)
{
    AVPacket *packet = av_packet_alloc();
    AVFrame *frame = av_frame_alloc();
    AVFrame *transfer = av_frame_alloc();
    struct AVMD5 *md5 = av_md5_alloc();
    int count = 0, eof = 0, ret = AVERROR(ENOMEM);
    if (!packet || !frame || !transfer || !md5)
        goto done;

    for (;;) {
        ret = avcodec_receive_frame(codec, frame);
        if (ret == AVERROR_EOF)
            break;
        if (ret == AVERROR(EAGAIN)) {
            if (eof)
                break;
            do {
                av_packet_unref(packet);
                ret = av_read_frame(format, packet);
            } while (ret >= 0 && packet->stream_index != stream);
            if (ret < 0 && ret != AVERROR_EOF)
                goto done;
            eof = ret == AVERROR_EOF;
            ret = avcodec_send_packet(codec, eof ? NULL : packet);
            if (ret < 0)
                goto done;
            continue;
        }
        if (ret < 0)
            goto done;
        ret = checksum(frame, transfer, md5, phase, first_pts, &count);
        av_frame_unref(frame);
        av_frame_unref(transfer);
        if (ret < 0 || (limit && count == limit))
            goto done;
    }
    ret = ret == AVERROR_EOF ? 0 : ret;

done:
    fprintf(stderr, "seek probe phase %d output %d, status %d\n", phase, count, ret);
    av_packet_free(&packet);
    av_frame_free(&frame);
    av_frame_free(&transfer);
    av_free(md5);
    return ret < 0 ? ret : count;
}

int main(int argc, char **argv)
{
    AVFormatContext *format = NULL;
    AVCodecContext *codec = NULL;
    const AVCodec *decoder;
    int stream, ret;
    int64_t seek_pts;
    int preseek = 80, full = 600, after_seek = 300;
    if (argc < 2)
        return 2;
    if ((ret = avformat_open_input(&format, argv[1], NULL, NULL)) < 0 ||
        (ret = avformat_find_stream_info(format, NULL)) < 0 ||
        (ret = av_find_best_stream(format, AVMEDIA_TYPE_VIDEO, -1, -1, &decoder, 0)) < 0)
        goto done;
    stream = ret;
    seek_pts = av_rescale_q(10, (AVRational){1, 1}, format->streams[stream]->time_base);
    const char *short_sample = getenv("ASL_SEEK_SHORT_SAMPLE");
    if (short_sample && *short_sample) {
        const AVStream *video = format->streams[stream];
        if (video->nb_frames < 4 || video->duration <= 0) { ret = AVERROR_INVALIDDATA; goto done; }
        preseek = 2;
        full = video->nb_frames;
        after_seek = 0;
        seek_pts = video->duration / 2;
    }
    codec = avcodec_alloc_context3(decoder);
    if (!codec) {
        ret = AVERROR(ENOMEM);
        goto done;
    }
    if ((ret = avcodec_parameters_to_context(codec, format->streams[stream]->codecpar)) < 0)
        goto done;
    codec->thread_count = 8;
    if (argc == 3) {
        ret = av_hwdevice_ctx_create(&codec->hw_device_ctx, AV_HWDEVICE_TYPE_VAAPI, argv[2], NULL, 0);
        if (ret < 0)
            goto done;
        codec->get_format = prefer_vaapi;
    }
    if ((ret = avcodec_open2(codec, decoder, NULL)) < 0 ||
        (ret = decode_phase(format, codec, stream, 0, preseek, INT64_MIN)) != preseek)
        goto done;

    // Seek while the backend can still have in-flight frames.
    if ((ret = av_seek_frame(format, stream, 0, AVSEEK_FLAG_BACKWARD)) < 0)
        goto done;
    avcodec_flush_buffers(codec);
    if ((ret = decode_phase(format, codec, stream, 1, 0, 0)) != full)
        goto done;

    // Reuse the same AVCodecContext after a completed EOS.
    if ((ret = av_seek_frame(format, stream, seek_pts, AVSEEK_FLAG_BACKWARD)) < 0)
        goto done;
    avcodec_flush_buffers(codec);
    if ((ret = decode_phase(format, codec, stream, 2, 0, seek_pts)) <= 0 ||
        (after_seek && ret != after_seek))
        goto done;
    ret = 0;

done:
    avcodec_free_context(&codec);
    avformat_close_input(&format);
    return ret != 0;
}

