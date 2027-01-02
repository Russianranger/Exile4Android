/*
 * The way from Wine's sound to the loudspeaker: a plugin for the ALSA library that plays through Android's own AAudio, in the
 * same process.
 *
 * Wine fills the ring of 60 ms every 10 ms, so that is how late a sound comes, and how long the game may hold its breath. Android
 * only begins to play once its own buffer is full. So that has the size of the ring: with a larger one it would wait forever.
 */
#define PIC 1   /* Otherwise the library's headers leave out the name by which it looks for the plugin. */
#include <aaudio/AAudio.h>
#include <alsa/asoundlib.h>
#include <alsa/pcm_external.h>
#include <dlfcn.h>
#include <stdbool.h>
#include <stdlib.h>
#include <time.h>

typedef struct {
    snd_pcm_ioplug_t io;
    AAudioStream *stream;   /* None while Android has no output, for example while headphones are being changed. */
    int64_t written, heard; /* In frames, since the sound was prepared. */
    int64_t since;          /* When it would have begun without a break, for the time without an output. */
    int64_t tried;          /* When an output was last looked for. */
    bool runs;
} sound_t;

static int64_t now(void)
{
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000000000LL + t.tv_nsec;
}

static void leave(sound_t *s)
{
    if (s->stream) AAudioStream_close(s->stream);
    s->stream = NULL;
    s->since = now() - s->heard * 1000000000 / s->io.rate;
}

static bool enter(sound_t *s)
{
    AAudioStreamBuilder *wanted;
    leave(s);
    s->tried = now();
    if (AAudio_createStreamBuilder(&wanted) != AAUDIO_OK) return false;
    AAudioStreamBuilder_setSampleRate(wanted, (int32_t)s->io.rate);
    AAudioStreamBuilder_setChannelCount(wanted, (int32_t)s->io.channels);
    AAudioStreamBuilder_setFormat(wanted, s->io.format == SND_PCM_FORMAT_S16_LE ? AAUDIO_FORMAT_PCM_I16 : AAUDIO_FORMAT_PCM_FLOAT);
    AAudioStreamBuilder_setUsage(wanted, AAUDIO_USAGE_GAME);
    /* Otherwise many devices collect a fifth of a second of it first, which is too late for a game. */
    AAudioStreamBuilder_setPerformanceMode(wanted, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setBufferCapacityInFrames(wanted, (int32_t)s->io.buffer_size * 2);
    if (AAudioStreamBuilder_openStream(wanted, &s->stream) != AAUDIO_OK) s->stream = NULL;
    AAudioStreamBuilder_delete(wanted);
    if (!s->stream) return false;
    /* Where it has to be larger all the same, silence takes up the rest. */
    for (int32_t rest = AAudioStream_setBufferSizeInFrames(s->stream, (int32_t)s->io.buffer_size) - (int32_t)s->io.buffer_size; rest > 0;) {
        static const float silence[1024];
        aaudio_result_t done = AAudioStream_write(s->stream, silence, rest < 512 ? rest : 512, 0);
        if (done <= 0) break;
        rest -= done;
    }
    if (s->runs && AAudioStream_requestStart(s->stream) != AAUDIO_OK) leave(s);
    return s->stream != NULL;
}

static int sound_prepare(snd_pcm_ioplug_t *io)
{
    sound_t *s = io->private_data;
    s->written = s->heard = 0;
    s->runs = false;
    enter(s);
    return 0;
}

static int sound_start(snd_pcm_ioplug_t *io)
{
    sound_t *s = io->private_data;
    s->runs = true;
    s->since = now() - s->heard * 1000000000 / s->io.rate;
    if (s->stream && AAudioStream_requestStart(s->stream) != AAUDIO_OK) leave(s);
    return 0;
}

static int sound_stop(snd_pcm_ioplug_t *io)
{
    sound_t *s = io->private_data;
    s->runs = false;
    /* What is still in there must not come out later. It is prepared anew before it plays again. */
    leave(s);
    return 0;
}

static int sound_close(snd_pcm_ioplug_t *io)
{
    sound_t *s = io->private_data;
    leave(s);
    free(s);
    return 0;
}

/* How much of it has been heard. The library wants that as a place in its ring, and only steps shorter than the whole ring. */
static snd_pcm_sframes_t sound_pointer(snd_pcm_ioplug_t *io)
{
    sound_t *s = io->private_data;
    int64_t size = (int64_t)io->buffer_size, heard;
    if (s->stream) {
        int64_t waiting = AAudioStream_getFramesWritten(s->stream) - AAudioStream_getFramesRead(s->stream);
        heard = s->written - (waiting > 0 ? waiting : 0);
    }
    else heard = s->runs ? (now() - s->since) * io->rate / 1000000000 : 0;
    if (heard > s->written) heard = s->written;
    if (heard > s->heard + size - 1) heard = s->heard + size - 1;
    if (heard > s->heard) s->heard = heard;
    return s->heard % size;
}

static snd_pcm_sframes_t sound_transfer(snd_pcm_ioplug_t *io, const snd_pcm_channel_area_t *areas, snd_pcm_uframes_t offset, snd_pcm_uframes_t size)
{
    sound_t *s = io->private_data;
    const char *data = (const char *)areas->addr + (areas->first + areas->step * offset) / 8;
    aaudio_result_t done = AAUDIO_ERROR_DISCONNECTED;
    if (s->stream) done = AAudioStream_write(s->stream, data, (int32_t)size, 0);
    /* The output has changed, or there is none at the moment. The game goes on without it until there is one. */
    if (done < 0 && (s->stream || now() - s->tried > 1000000000) && enter(s)) AAudioStream_write(s->stream, data, (int32_t)size, 0);
    /* What did not fit is lost. That happens only after a pause, when nobody misses it. */
    s->written += (int64_t)size;
    return (snd_pcm_sframes_t)size;
}

static const snd_pcm_ioplug_callback_t CALLS = {
    .start = sound_start, .stop = sound_stop, .pointer = sound_pointer, .transfer = sound_transfer,
    .close = sound_close, .prepare = sound_prepare,
};

SND_PCM_PLUGIN_DEFINE_FUNC(aaudio)
{
    static const unsigned int access[] = {SND_PCM_ACCESS_RW_INTERLEAVED}, format[] = {SND_PCM_FORMAT_FLOAT_LE, SND_PCM_FORMAT_S16_LE};
    (void)root, (void)conf;
    if (stream != SND_PCM_STREAM_PLAYBACK) return -ENOTSUP;
    sound_t *s = calloc(1, sizeof *s);
    if (!s) return -ENOMEM;
    /* Of Android's two ways with little delay the one that every device has. The other one has buffers of its own sizes. */
    void *library = dlopen("libaaudio.so", RTLD_NOW);
    int32_t (*direct)(int32_t) = library ? (int32_t (*)(int32_t))dlsym(library, "AAudio_setMMapPolicy") : NULL;
    if (direct) direct(1 /* never */);
    s->io.version = SND_PCM_IOPLUG_VERSION;
    s->io.name = "Android";
    s->io.callback = &CALLS;
    s->io.private_data = s;
    s->io.poll_fd = -1;
    int error = snd_pcm_ioplug_create(&s->io, name, stream, mode);
    if (error < 0) {
        free(s);
        return error;
    }
    /* Android's own rate. Every other one would be converted once more. */
    if ((error = snd_pcm_ioplug_set_param_list(&s->io, SND_PCM_IOPLUG_HW_ACCESS, 1, access)) < 0
        || (error = snd_pcm_ioplug_set_param_list(&s->io, SND_PCM_IOPLUG_HW_FORMAT, 2, format)) < 0
        || (error = snd_pcm_ioplug_set_param_minmax(&s->io, SND_PCM_IOPLUG_HW_CHANNELS, 1, 2)) < 0
        || (error = snd_pcm_ioplug_set_param_minmax(&s->io, SND_PCM_IOPLUG_HW_RATE, 48000, 48000)) < 0
        || (error = snd_pcm_ioplug_set_param_minmax(&s->io, SND_PCM_IOPLUG_HW_PERIOD_BYTES, 256, 1 << 16)) < 0
        || (error = snd_pcm_ioplug_set_param_minmax(&s->io, SND_PCM_IOPLUG_HW_PERIODS, 6, 64)) < 0) {
        snd_pcm_ioplug_delete(&s->io);
        return error;
    }
    *pcmp = s->io.pcm;
    return 0;
}
SND_PCM_PLUGIN_SYMBOL(aaudio);
