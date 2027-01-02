// The windows of the display server on Android's own compositor. Each window is one layer there. A picture of the game goes from
// the memory in which it was drawn straight to the display, which also enlarges it: nothing here copies or draws it again.
// Only what programs draw without the graphics processor is copied, once for each change.
#include <android/hardware_buffer.h>
#include <android/native_window_jni.h>
#include <android/surface_control.h>
#include <jni.h>
#include <poll.h>
#include <pthread.h>
#include <stdlib.h>
#include <sys/resource.h>
#include <time.h>
#include <unistd.h>

namespace {

// Memory for what was drawn without the graphics processor. It is used again once the compositor has finished with it.
struct Sheet { AHardwareBuffer *buffer; int width, height; bool busy; Sheet *next; };

// What a layer shows. The compositor may read it until the layer shows something else.
struct Picture {
    AHardwareBuffer *buffer;
    Sheet *sheet;       // for memory of our own
    jobject idle;       // whom to tell that the memory is free again
    int64_t notBefore;  // and the earliest time for it
    bool clear;         // lets through what lies behind it
    int fence;
    Picture *next;
};

struct Layer {
    int id, order, x, y;
    ARect crop;
    bool placed;
    float rate;
    ASurfaceControl *control;
    Picture *picture;
    Layer *next;
};

struct Replaced { ASurfaceControl *control; Picture *picture; };

JavaVM *vm;
jmethodID run;
pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;       // for all of these
ASurfaceControl *root;
Layer *layers;
Sheet *sheets;
float rate;
pthread_mutex_t queueLock = PTHREAD_MUTEX_INITIALIZER;  // for the pictures that go back
pthread_cond_t queued = PTHREAD_COND_INITIALIZER;
Picture *first, **last = &first;

void giveBack(Picture *picture, int fence) {
    picture->fence = fence;
    picture->next = nullptr;
    pthread_mutex_lock(&queueLock);
    *last = picture;
    last = &picture->next;
    pthread_cond_signal(&queued);
    pthread_mutex_unlock(&queueLock);
}

// Waits until nobody reads a picture any more, and until its time has come, and tells the program that drew it.
void *returner(void *) {
    JNIEnv *env;
    JavaVMAttachArgs args = {JNI_VERSION_1_6, "pictures", nullptr};
    if (vm->AttachCurrentThreadAsDaemon(&env, &args) != JNI_OK) return nullptr;
    setpriority(PRIO_PROCESS, 0, -8);
    while (true) {
        pthread_mutex_lock(&queueLock);
        while (!first) pthread_cond_wait(&queued, &queueLock);
        Picture *picture = first;
        first = picture->next;
        if (!first) last = &first;
        pthread_mutex_unlock(&queueLock);
        if (picture->fence >= 0) {
            pollfd released = {picture->fence, POLLIN, 0};
            poll(&released, 1, 500);
            close(picture->fence);
        }
        if (picture->idle) {
            timespec at = {(time_t)(picture->notBefore / 1000000000), (long)(picture->notBefore % 1000000000)};
            while (clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &at, nullptr) != 0) {}
            env->CallVoidMethod(picture->idle, run);
            if (env->ExceptionCheck()) env->ExceptionClear();
            env->DeleteGlobalRef(picture->idle);
        }
        AHardwareBuffer_release(picture->buffer);
        if (picture->sheet) {
            pthread_mutex_lock(&lock);
            picture->sheet->busy = false;
            pthread_mutex_unlock(&lock);
        }
        free(picture);
    }
}

// Android has taken the new picture. What the layer showed before is free once its fence has passed.
void replaced(void *context, ASurfaceTransactionStats *stats) {
    auto *before = (Replaced *)context;
    ASurfaceControl **controls = nullptr;
    size_t count = 0;
    int fence = -1;
    ASurfaceTransactionStats_getASurfaceControls(stats, &controls, &count);
    for (size_t i = 0; i < count; i++) {
        if (controls[i] == before->control) fence = ASurfaceTransactionStats_getPreviousReleaseFenceFd(stats, controls[i]);
    }
    ASurfaceTransactionStats_releaseASurfaceControls(controls);
    giveBack(before->picture, fence);
    free(before);
}

Layer *layerOf(int id) {
    for (Layer *layer = layers; layer; layer = layer->next) if (layer->id == id) return layer;
    auto *layer = (Layer *)calloc(1, sizeof(Layer));
    layer->id = id;
    layer->next = layers;
    layers = layer;
    return layer;
}

void position(ASurfaceTransaction *transaction, Layer *layer) {
    ASurfaceTransaction_setZOrder(transaction, layer->control, layer->order);
    ASurfaceTransaction_setPosition(transaction, layer->control, layer->x, layer->y);
    ASurfaceTransaction_setCrop(transaction, layer->control, layer->crop);
}

void fill(ASurfaceTransaction *transaction, Layer *layer, int ready) {
    Picture *picture = layer->picture;
    ASurfaceTransaction_setBuffer(transaction, layer->control, picture->buffer, ready);
    ASurfaceTransaction_setBufferTransparency(transaction, layer->control,
        picture->clear ? ASURFACE_TRANSACTION_TRANSPARENCY_TRANSPARENT : ASURFACE_TRANSACTION_TRANSPARENCY_OPAQUE);
    if (picture->idle && layer->rate != rate) {
        ASurfaceTransaction_setFrameRate(transaction, layer->control, rate, ANATIVEWINDOW_FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
        layer->rate = rate;
    }
}

// Takes the layer itself away. Its picture stays, in case the window is seen again.
void withdraw(ASurfaceTransaction *transaction, Layer *layer) {
    if (!layer->control) return;
    ASurfaceTransaction_reparent(transaction, layer->control, nullptr);
    ASurfaceControl_release(layer->control);
    layer->control = nullptr;
}

// Only a window that can be seen, and has something to show, is a layer.
void settle(ASurfaceTransaction *transaction, Layer *layer, int ready = -1) {
    if (!root || !layer->placed || !layer->picture) {
        withdraw(transaction, layer);
        return;
    }
    if (layer->control || !(layer->control = ASurfaceControl_create(root, "window"))) return;
    layer->rate = 0;
    ASurfaceTransaction_setBufferDataSpace(transaction, layer->control, ADATASPACE_SRGB);
    position(transaction, layer);
    fill(transaction, layer, ready);
    ASurfaceTransaction_setVisibility(transaction, layer->control, ASURFACE_TRANSACTION_VISIBILITY_SHOW);
}

void show(int id, Picture *picture, int ready) {
    Layer *layer = layerOf(id);
    Picture *before = layer->picture;
    layer->picture = picture;
    if (!root || !layer->placed) {
        // Nobody sees this window, so what it held is free at once.
        if (ready >= 0) close(ready);
        if (before) giveBack(before, -1);
        return;
    }
    ASurfaceTransaction *transaction = ASurfaceTransaction_create();
    if (layer->control) fill(transaction, layer, ready);
    else settle(transaction, layer, ready);
    if (before && layer->control) {
        auto *context = (Replaced *)malloc(sizeof(Replaced));
        *context = {layer->control, before};
        ASurfaceTransaction_setOnComplete(transaction, context, replaced);
    }
    else if (before) giveBack(before, -1);
    ASurfaceTransaction_apply(transaction);
    ASurfaceTransaction_delete(transaction);
}

Sheet *freeSheet(int width, int height) {
    int spare = 0;
    for (Sheet **at = &sheets; *at;) {
        Sheet *sheet = *at;
        if (!sheet->busy && sheet->width == width && sheet->height == height) return sheet;
        if (!sheet->busy && ++spare > 2) {
            *at = sheet->next;
            AHardwareBuffer_release(sheet->buffer);
            free(sheet);
        }
        else at = &sheet->next;
    }
    AHardwareBuffer_Desc wanted = {};
    wanted.width = (uint32_t)width;
    wanted.height = (uint32_t)height;
    wanted.layers = 1;
    wanted.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
    wanted.usage = AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN | AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_COMPOSER_OVERLAY;
    AHardwareBuffer *buffer = nullptr;
    if (AHardwareBuffer_allocate(&wanted, &buffer) != 0) return nullptr;
    auto *sheet = (Sheet *)calloc(1, sizeof(Sheet));
    *sheet = {buffer, width, height, false, sheets};
    sheets = sheet;
    return sheet;
}

}  // namespace

#define NATIVE(result, name, ...) extern "C" JNIEXPORT result JNICALL Java_io_github_russianranger_exile4android_Compositor_##name([[maybe_unused]] JNIEnv *env, jclass, ##__VA_ARGS__)

NATIVE(void, start) {
    if (vm) return;
    env->GetJavaVM(&vm);
    run = env->GetMethodID(env->FindClass("java/lang/Runnable"), "run", "()V");
    pthread_t thread;
    pthread_create(&thread, nullptr, returner, nullptr);
    pthread_detach(thread);
}

// Where the windows appear, or null when nobody can see them. The picture keeps its shape, and the display enlarges it.
NATIVE(void, surface, jobject surface, jint width, jint height, jfloat left, jfloat top, jfloat scale) {
    pthread_mutex_lock(&lock);
    ASurfaceTransaction *transaction = ASurfaceTransaction_create();
    for (Layer *layer = layers; layer; layer = layer->next) withdraw(transaction, layer);
    if (root) {
        ASurfaceTransaction_reparent(transaction, root, nullptr);
        ASurfaceControl_release(root);
        root = nullptr;
    }
    ANativeWindow *window = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
    if (window) {
        root = ASurfaceControl_createFromWindow(window, "game");
        ANativeWindow_release(window);
    }
    if (root) {
        ASurfaceTransaction_setPosition(transaction, root, (int32_t)left, (int32_t)top);
        ASurfaceTransaction_setScale(transaction, root, scale, scale);
        ASurfaceTransaction_setCrop(transaction, root, ARect{0, 0, width, height});
        ASurfaceTransaction_setVisibility(transaction, root, ASURFACE_TRANSACTION_VISIBILITY_SHOW);
        for (Layer *layer = layers; layer; layer = layer->next) settle(transaction, layer);
    }
    ASurfaceTransaction_apply(transaction);
    ASurfaceTransaction_delete(transaction);
    pthread_mutex_unlock(&lock);
}

// How often the game shows a picture, so that the display can go as slowly as that allows.
NATIVE(void, rate, jfloat pictures) {
    pthread_mutex_lock(&lock);
    rate = pictures;
    pthread_mutex_unlock(&lock);
}

// All windows that can be seen, from the back to the front: number, place, and the part of each that is visible.
NATIVE(void, place, jintArray list, jint count) {
    jint *values = env->GetIntArrayElements(list, nullptr);
    if (!values) return;
    pthread_mutex_lock(&lock);
    for (Layer *layer = layers; layer; layer = layer->next) if (layer->id) layer->placed = false;
    ASurfaceTransaction *transaction = ASurfaceTransaction_create();
    for (int i = 0; i < count; i++) {
        jint *v = values + i * 7;
        Layer *layer = layerOf(v[0]);
        ARect crop = {v[3], v[4], v[5], v[6]};
        bool same = layer->order == i && layer->x == v[1] && layer->y == v[2] && layer->crop.left == crop.left && layer->crop.top == crop.top
            && layer->crop.right == crop.right && layer->crop.bottom == crop.bottom;
        layer->placed = true;
        layer->order = i;
        layer->x = v[1];
        layer->y = v[2];
        layer->crop = crop;
        if (layer->control && !same) position(transaction, layer);
    }
    for (Layer *layer = layers; layer; layer = layer->next) settle(transaction, layer);
    ASurfaceTransaction_apply(transaction);
    ASurfaceTransaction_delete(transaction);
    pthread_mutex_unlock(&lock);
    env->ReleaseIntArrayElements(list, values, JNI_ABORT);
}

NATIVE(void, present, jint window, jlong buffer, jlong notBefore, jobject idle) {
    auto *picture = (Picture *)calloc(1, sizeof(Picture));
    picture->buffer = (AHardwareBuffer *)(intptr_t)buffer;
    picture->idle = env->NewGlobalRef(idle);
    picture->notBefore = notBefore;
    AHardwareBuffer_acquire(picture->buffer);
    pthread_mutex_lock(&lock);
    show(window, picture, -1);
    pthread_mutex_unlock(&lock);
}

// Shows what programs have drawn in ordinary memory, as blue, green, red and one more byte for each pixel.
NATIVE(void, draw, jint window, jobject pixels, jint width, jint height, jboolean clear) {
    auto *from = (uint32_t *)env->GetDirectBufferAddress(pixels);
    if (!from || width <= 0 || height <= 0 || env->GetDirectBufferCapacity(pixels) < (jlong)width * height * 4) return;
    pthread_mutex_lock(&lock);
    Sheet *sheet = freeSheet(width, height);
    if (sheet) sheet->busy = true;
    pthread_mutex_unlock(&lock);
    if (!sheet) return;
    void *memory = nullptr;
    bool ok = AHardwareBuffer_lock(sheet->buffer, AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN, -1, nullptr, &memory) == 0;
    int ready = -1;
    if (ok) {
        AHardwareBuffer_Desc real;
        AHardwareBuffer_describe(sheet->buffer, &real);
        uint32_t *to = (uint32_t *)memory, solid = clear ? 0 : 0xff000000u;
        for (int y = 0; y < height; y++, from += width, to += real.stride) {
            for (int x = 0; x < width; x++) {
                uint32_t v = from[x];
                to[x] = (v & 0xff00ff00u) | (v >> 16 & 0xff) | (v & 0xff) << 16 | solid;
            }
        }
        AHardwareBuffer_unlock(sheet->buffer, &ready);
    }
    pthread_mutex_lock(&lock);
    if (ok) {
        auto *picture = (Picture *)calloc(1, sizeof(Picture));
        picture->buffer = sheet->buffer;
        picture->sheet = sheet;
        picture->clear = clear;
        AHardwareBuffer_acquire(picture->buffer);
        show(window, picture, ready);
    }
    else sheet->busy = false;
    pthread_mutex_unlock(&lock);
}

// The mouse pointer is layer 0, in front of everything.
NATIVE(void, pointer, jint x, jint y, jint width, jint height, jboolean visible) {
    pthread_mutex_lock(&lock);
    Layer *layer = layerOf(0);
    layer->order = 1 << 20;
    layer->x = x;
    layer->y = y;
    layer->crop = {0, 0, width, height};
    layer->placed = visible;
    ASurfaceTransaction *transaction = ASurfaceTransaction_create();
    if (layer->control) position(transaction, layer);
    settle(transaction, layer);
    ASurfaceTransaction_apply(transaction);
    ASurfaceTransaction_delete(transaction);
    pthread_mutex_unlock(&lock);
}

// A window that no longer exists.
NATIVE(void, remove, jint window) {
    pthread_mutex_lock(&lock);
    for (Layer **at = &layers; *at; at = &(*at)->next) {
        Layer *layer = *at;
        if (layer->id != window) continue;
        *at = layer->next;
        if (layer->control) {
            ASurfaceTransaction *transaction = ASurfaceTransaction_create();
            if (layer->picture) {
                auto *context = (Replaced *)malloc(sizeof(Replaced));
                *context = {layer->control, layer->picture};
                ASurfaceTransaction_setOnComplete(transaction, context, replaced);
            }
            withdraw(transaction, layer);
            ASurfaceTransaction_apply(transaction);
            ASurfaceTransaction_delete(transaction);
        }
        else if (layer->picture) giveBack(layer->picture, -1);
        free(layer);
        break;
    }
    pthread_mutex_unlock(&lock);
}
