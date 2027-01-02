#include <jni.h>
#include <string.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <unistd.h>

#include <android/hardware_buffer.h>

#define WHITE 0xffffff
#define BLACK 0x000000

enum GCFunction {GCF_CLEAR, GCF_AND, GCF_AND_REVERSE, GCF_COPY, GCF_AND_INVERTED, GCF_NO_OP, GCF_XOR, GCF_OR, GCF_NOR, GCF_EQUIV, GCF_INVERT, GCF_OR_REVERSE, GCF_COPY_INVERTED, GCF_OR_INVERTED, GCF_NAND, GCF_SET};

static int packColor(int8_t r, int8_t g, int8_t b) {
    return ((r & 0xff) << 16) | ((g & 0xff) << 8) | (b & 0xff);
}

static int8_t getBit(uint8_t *line, int x) {
    uint8_t mask = (1 << (x & 7));
    line += (x >> 3);
    return (*line & mask) ? 1 : 0;
}

static int getBitmapBytePad(int width) {
    return ((width + 32 - 1) >> 5) << 2;
}

static int setPixelOp(int srcColor, int dstColor, enum GCFunction gcFunction) {
    switch (gcFunction) {
        case GCF_CLEAR:
            return BLACK;
        case GCF_AND:
            return srcColor & dstColor;
        case GCF_AND_REVERSE:
            return srcColor & ~dstColor;
        case GCF_COPY:
            return srcColor;
        case GCF_AND_INVERTED:
            return ~srcColor & dstColor;
        case GCF_XOR:
            return srcColor ^ dstColor;
        case GCF_OR:
            return srcColor | dstColor;
        case GCF_NOR:
            return ~srcColor & ~dstColor;
        case GCF_EQUIV:
            return ~srcColor ^ dstColor;
        case GCF_INVERT:
            return ~dstColor;
        case GCF_OR_REVERSE:
            return srcColor | ~dstColor;
        case GCF_COPY_INVERTED:
            return ~srcColor;
        case GCF_OR_INVERTED:
            return ~srcColor | dstColor;
        case GCF_NAND:
            return ~srcColor | ~dstColor;
        case GCF_SET:
            return WHITE;
        case GCF_NO_OP:
        default:
            return dstColor;
    }
}

// Changed for Exile4Android: the contents are ordinary memory, and the callers have checked that every pixel lies within it.

JNIEXPORT void JNICALL
Java_com_winlator_cmod_xserver_Drawable_drawBitmap(JNIEnv *env, jclass obj, jint width, jint height, jobject srcData, jint length,
                                              jint dstStride, jint dstHeight, jobject dstData) {
    (void)obj;
    uint8_t *src = (*env)->GetDirectBufferAddress(env, srcData);
    int *dst = (*env)->GetDirectBufferAddress(env, dstData);
    if (!src || !dst) return;

    int stride = getBitmapBytePad(width);
    for (int y = 0; y < height && y < dstHeight && (y + 1) * stride <= length; y++) {
        for (int x = 0; x < width && x < dstStride; x++) dst[y * dstStride + x] = getBit(src + y * stride, x) ? WHITE : BLACK;
    }
}

JNIEXPORT void JNICALL
Java_com_winlator_cmod_xserver_Drawable_copyArea(JNIEnv *env, jclass obj, jint srcX, jint srcY, jint dstX, jint dstY,
                                            jint width, jint height, jint srcStride, jint dstStride,
                                            jobject srcData, jobject dstData, jint gcFunction) {
    (void)obj;
    uint32_t *src = (*env)->GetDirectBufferAddress(env, srcData);
    uint32_t *dst = (*env)->GetDirectBufferAddress(env, dstData);
    if (!src || !dst) return;
    src += srcX + (size_t)srcY * srcStride;
    dst += dstX + (size_t)dstY * dstStride;
    // Within one content the areas may overlap.
    bool backwards = dst > src;
    for (int i = 0; i < height; i++) {
        int y = backwards ? height - 1 - i : i;
        uint32_t *from = src + (size_t)y * srcStride, *to = dst + (size_t)y * dstStride;
        if (gcFunction == GCF_COPY) memmove(to, from, (size_t)width * 4);
        else for (int j = 0; j < width; j++) {
            int x = backwards ? width - 1 - j : j;
            to[x] = (to[x] & 0xff000000) | (setPixelOp(from[x] & 0xffffff, to[x] & 0xffffff, gcFunction) & 0xffffff);
        }
    }
}

JNIEXPORT void JNICALL
Java_com_winlator_cmod_xserver_Drawable_fillRect(JNIEnv *env, jclass obj, jint x, jint y, jint width, jint height, jint color,
                                            jint stride, jobject data) {
    (void)obj;
    uint32_t *to = (*env)->GetDirectBufferAddress(env, data);
    if (!to) return;
    to += x + (size_t)y * stride;
    for (int i = 0; i < height; i++, to += stride) for (int j = 0; j < width; j++) to[j] = 0xff000000u | (uint32_t)color;
}

JNIEXPORT void JNICALL
Java_com_winlator_cmod_xserver_Drawable_drawLine(JNIEnv *env, jclass obj, jint x0, jint y0, jint x1, jint y1, jint color, jint lineWidth,
                                            jint stride, jobject data) {
    (void)obj;
    uint32_t *to = (*env)->GetDirectBufferAddress(env, data);
    if (!to) return;
    int dx =  abs(x1 - x0);
    int dy = -abs(y1 - y0);
    int8_t sx = x0 < x1 ? 1 : -1;
    int8_t sy = y0 < y1 ? 1 : -1;
    int e1 = dx + dy, e2;

    while (true) {
        for (int i = 0; i < lineWidth; i++) for (int j = 0; j < lineWidth; j++) to[x0 + j + (size_t)(y0 + i) * stride] = 0xff000000u | (uint32_t)color;
        if (x0 == x1 && y0 == y1) break;

        e2 = e1 * 2;
        if (e2 >= dy) {
            e1 += dy;
            x0 += sx;
        }
        if (e2 <= dx) {
            e1 += dx;
            y0 += sy;
        }
    }
}

JNIEXPORT void JNICALL
Java_com_winlator_cmod_xserver_Drawable_drawAlphaMaskedBitmap(JNIEnv *env, jclass obj,
                                                         jbyte foreRed, jbyte foreGreen, jbyte foreBlue,
                                                         jbyte backRed, jbyte backGreen, jbyte backBlue,
                                                         jint pixels, jobject srcData, jobject maskData, jobject dstData) {
    (void)obj;
    int *src = (*env)->GetDirectBufferAddress(env, srcData);
    int *mask = (*env)->GetDirectBufferAddress(env, maskData);
    int *dst = (*env)->GetDirectBufferAddress(env, dstData);
    if (!src || !mask || !dst) return;

    int foreColor = packColor(foreRed, foreGreen, foreBlue);
    int backColor = packColor(backRed, backGreen, backBlue);
    for (int i = 0; i < pixels; i++) {
        dst[i] = (mask[i] & WHITE) == WHITE ? ((src[i] & WHITE) == WHITE ? foreColor : backColor) | (int)0xff000000 : 0;
    }
}

// The way in which the graphics layer hands over its memory, from Winlator's gpu_image.c: it waits for one byte, then sends the handle.
JNIEXPORT jlong JNICALL
Java_com_winlator_cmod_xserver_Drawable_receiveBuffer(JNIEnv *env, jclass obj, jint fd) {
    (void)env; (void)obj;
    AHardwareBuffer *buffer = NULL;
    uint8_t ready = 1;
    if (write(fd, &ready, 1) != 1 || AHardwareBuffer_recvHandleFromUnixSocket(fd, &buffer) != 0) return 0;
    return (jlong)(intptr_t)buffer;
}

JNIEXPORT void JNICALL
Java_com_winlator_cmod_xserver_Drawable_releaseBuffer(JNIEnv *env, jclass obj, jlong buffer) {
    (void)env; (void)obj;
    AHardwareBuffer_release((AHardwareBuffer *)(intptr_t)buffer);
}
