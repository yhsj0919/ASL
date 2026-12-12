#define _GNU_SOURCE
#include <dlfcn.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <libavcodec/avcodec.h>
#include <libavcodec/bsf.h>

enum { MAX_PACKETS = 128, MAX_PACKET_BYTES = 8 * 1024 * 1024, MAX_QUEUED_BYTES = 32 * 1024 * 1024 };

struct entry {
    struct entry *next;
    AVPacket *packet;
};
struct stream {
    struct stream *next;
    AVCodecContext *codec;
    AVBSFContext *bsf;
    AVCodecParserContext *parser;
    AVCodecContext *parse_codec;
    struct entry *first, *last;
    unsigned count;
    size_t queued_bytes;
    int eof;
    void (*reset_va)(void *, unsigned, int);
    void *display;
    unsigned context;

};
unsigned asl_vvc_bridge_version(void) {
    unsigned (*version)(void) = dlsym(RTLD_NEXT, "avcodec_version");
    return version && (version() >> 16) == LIBAVCODEC_VERSION_MAJOR ? 1 : 0;
}

#define VVC_API_SYMBOLS(X) \
    X(av_bsf_alloc) \
    X(av_bsf_get_by_name) \
    X(av_bsf_init) \
    X(av_bsf_free) \
    X(av_bsf_flush) \
    X(av_bsf_send_packet) \
    X(av_bsf_receive_packet) \
    X(avcodec_parameters_from_context) \
    X(av_packet_clone) \
    X(av_packet_free) \
    X(av_parser_init) \
    X(av_parser_parse2) \
    X(av_parser_close) \
    X(avcodec_alloc_context3) \
    X(avcodec_find_decoder) \
    X(avcodec_free_context)

#define API_FIELD(fn) __typeof__(&fn) fn;
static struct {
    VVC_API_SYMBOLS(API_FIELD)
} api;
#undef API_FIELD

/* Called with mutex held. Only cache a successful lookup, since the client
 * can load libavcodec after the first VA capability query. */
static int load_api(void) {
    static int ready;
    if (ready) return 1;
#define LOAD_FIELD(fn) api.fn = dlsym(RTLD_NEXT, #fn); if (!api.fn) return 0;
    VVC_API_SYMBOLS(LOAD_FIELD)
#undef LOAD_FIELD
    ready = 1;
    return 1;
}

static struct stream *streams;
static _Thread_local AVCodecContext *active_codec;
static pthread_mutex_t mutex = PTHREAD_MUTEX_INITIALIZER;

static struct stream *find(AVCodecContext *codec) {
    for (struct stream *s = streams; s; s = s->next)
        if (s->codec == codec) return s;
    return NULL;
}

static struct stream *open_stream(AVCodecContext *codec) {
    struct stream *s = calloc(1, sizeof(*s));
    if (!s) return NULL;
    if (api.av_bsf_alloc(api.av_bsf_get_by_name("vvc_mp4toannexb"), &s->bsf) < 0 ||
        api.avcodec_parameters_from_context(s->bsf->par_in, codec) < 0 ||
        api.av_bsf_init(s->bsf) < 0) {
        api.av_bsf_free(&s->bsf);
        free(s);
        return NULL;
    }
    s->codec = codec;
    s->next = streams;
    streams = s;
    return s;
}

static void pop(struct stream *s) {
    struct entry *e = s->first;
    s->first = e->next;
    if (!s->first) s->last = NULL;
    --s->count;
    s->queued_bytes -= e->packet->size;
    api.av_packet_free(&e->packet);
    free(e);
}
static void reset(struct stream *s) {
    if (!s) return;
    while (s->first) pop(s);
    s->eof = 0;
    api.av_bsf_flush(s->bsf);
}

typedef int (*matcher)(const uint8_t *, size_t, const uint8_t *, size_t);
size_t asl_vvc_take(void **owner, uint8_t *out, size_t capacity, size_t length,
                    matcher matches) {
    pthread_mutex_lock(&mutex);
    struct stream *found = NULL;
    for (struct stream *s = streams; s; s = s->next) {
        if (*owner && *owner != s->codec) continue;
        if (active_codec && active_codec != s->codec) continue;
        if (s->codec->pix_fmt != AV_PIX_FMT_VAAPI) continue;
        struct entry *e = s->first;
        if (!e || !matches(e->packet->data, e->packet->size, out, length)) continue;
        if (found) { found = NULL; break; }
        found = s;
    }
    size_t size = 0;
    if (found && (size_t)found->first->packet->size <= capacity) {
        *owner = found->codec;
        size = found->first->packet->size;
        memcpy(out, found->first->packet->data, size);
        pop(found);
    }
    pthread_mutex_unlock(&mutex);
    return size;
}

void asl_vvc_register(void *owner, void (*reset_va)(void *, unsigned, int),
                      void *display, unsigned context) {
    pthread_mutex_lock(&mutex);
    struct stream *s = find(owner);
    if (s) {
        s->reset_va = reset_va;
        s->display = display;
        s->context = context;
    }
    pthread_mutex_unlock(&mutex);
}

int asl_vvc_eof(void *owner) {
    pthread_mutex_lock(&mutex);
    struct stream *s = find(owner);
    int ready = s && s->eof && !s->count;
    pthread_mutex_unlock(&mutex);
    return ready;
}

static void set_initial_profile(struct stream *s, const AVPacket *packet) {
    if (s->codec->profile != AV_PROFILE_UNKNOWN) return;
    if (!s->parser) {
        s->parser = api.av_parser_init(AV_CODEC_ID_VVC);
        s->parse_codec = api.avcodec_alloc_context3(api.avcodec_find_decoder(AV_CODEC_ID_VVC));
        if (!s->parser || !s->parse_codec) {
            if (s->parser) api.av_parser_close(s->parser);
            s->parser = NULL;
            api.avcodec_free_context(&s->parse_codec);
            return;
        }
        s->parser->flags |= PARSER_FLAG_COMPLETE_FRAMES;
    }
    uint8_t *data = NULL;
    int size = 0;
    if (api.av_parser_parse2(s->parser, s->parse_codec, &data, &size,
                            packet->data, packet->size, packet->pts,
                            packet->dts, packet->pos) < 0 || !size)
        return;
    if (s->parse_codec->profile == AV_PROFILE_UNKNOWN) return;
    s->codec->profile = s->parse_codec->profile;
    fprintf(stderr, "ASL VVC parsed profile %d\n", s->codec->profile);
    api.av_parser_close(s->parser);
    s->parser = NULL;
    api.avcodec_free_context(&s->parse_codec);
}

int avcodec_send_packet(AVCodecContext *codec, const AVPacket *packet) {
    int (*real)(AVCodecContext *, const AVPacket *) = dlsym(RTLD_NEXT, "avcodec_send_packet");
    if (!real) return AVERROR(ENOSYS);
    const char *enabled = getenv("ASL_VVC_VA_MAIN10");
    if (!enabled || strcmp(enabled, "1") || !asl_vvc_bridge_version() || codec->codec_id != AV_CODEC_ID_VVC)
        return real(codec, packet);
    pthread_mutex_lock(&mutex);
    struct stream *s = find(codec);
    if (!s && load_api()) s = open_stream(codec);
    struct entry *entry = NULL;
    const int end_of_stream = !packet || (!packet->data && !packet->size);
    if (s && end_of_stream) {
        s->eof = 1;
        fprintf(stderr, "ASL VVC real EOF queued=%u\n", s->count);
    } else if (s && s->count < MAX_PACKETS && packet->size > 0 &&
               packet->size <= MAX_PACKET_BYTES) {
        entry = calloc(1, sizeof(*entry));
        if (entry) entry->packet = api.av_packet_clone(packet);
        if (!entry || !entry->packet || api.av_bsf_send_packet(s->bsf, entry->packet) < 0 ||
            api.av_bsf_receive_packet(s->bsf, entry->packet) < 0 ||
            (size_t)entry->packet->size > MAX_QUEUED_BYTES - s->queued_bytes) {
            if (entry) api.av_packet_free(&entry->packet);
            free(entry);
            entry = NULL;
        } else {
            set_initial_profile(s, entry->packet);
            if (s->last) s->last->next = entry;
            else s->first = entry;
            s->last = entry;
            ++s->count;
            s->queued_bytes += entry->packet->size;
        }
    }
    pthread_mutex_unlock(&mutex);
    AVCodecContext *previous = active_codec;
    active_codec = codec;
    const int result = real(codec, packet);
    active_codec = previous;
    if (result < 0 && s) {
        pthread_mutex_lock(&mutex);
        if (entry && s->last == entry) {
            struct entry *prev = s->first;
            if (prev == entry) pop(s);
            else {
                while (prev && prev->next != entry) prev = prev->next;
                if (prev) {
                    prev->next = NULL;
                    s->last = prev;
                    --s->count;
                    s->queued_bytes -= entry->packet->size;
                    api.av_packet_free(&entry->packet);
                    free(entry);
                }
            }
        }
        if (end_of_stream && result == AVERROR(EAGAIN)) s->eof = 0;
        pthread_mutex_unlock(&mutex);
    }
    return result;
}

int avcodec_receive_frame(AVCodecContext *codec, AVFrame *frame) {
    int (*real)(AVCodecContext *, AVFrame *) = dlsym(RTLD_NEXT, "avcodec_receive_frame");
    AVCodecContext *previous = active_codec;
    if (!real) return AVERROR(ENOSYS);
    if (asl_vvc_bridge_version() && codec->codec_id == AV_CODEC_ID_VVC) active_codec = codec;
    int result = real(codec, frame);
    active_codec = previous;
    return result;
}

void avcodec_flush_buffers(AVCodecContext *codec) {
    void (*real)(AVCodecContext *) = dlsym(RTLD_NEXT, "avcodec_flush_buffers");
    if (!real) return;
    pthread_mutex_lock(&mutex);
    struct stream *s = find(codec);
    void (*notify)(void *, unsigned, int) = s ? s->reset_va : NULL;
    void *display = s ? s->display : NULL;
    unsigned context = s ? s->context : 0;
    int eof = s && s->eof && !s->count;
    pthread_mutex_unlock(&mutex);
    if (notify) notify(display, context, eof);
    real(codec);
    pthread_mutex_lock(&mutex);
    reset(find(codec));
    pthread_mutex_unlock(&mutex);
}

void avcodec_free_context(AVCodecContext **codec) {
    void (*real)(AVCodecContext **) = dlsym(RTLD_NEXT, "avcodec_free_context");
    if (!real) return;
    AVCodecContext *key = codec ? *codec : NULL;
    real(codec);
    pthread_mutex_lock(&mutex);
    struct stream **link = &streams;
    while (*link && (*link)->codec != key) link = &(*link)->next;
    if (*link) {
        struct stream *s = *link;
        *link = s->next;
        reset(s);
        api.av_bsf_free(&s->bsf);
        if (s->parser) api.av_parser_close(s->parser);
        if (s->parse_codec) api.avcodec_free_context(&s->parse_codec);
        free(s);
    }
    pthread_mutex_unlock(&mutex);
}