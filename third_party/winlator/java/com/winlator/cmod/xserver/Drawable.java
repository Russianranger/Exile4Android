package com.winlator.cmod.xserver;

import com.winlator.cmod.core.Callback;
import com.winlator.cmod.math.Mathf;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * What a window or a pixmap holds. Changed for Exile4Android: the content is ordinary memory, four bytes for each pixel in
 * the order blue, green, red. Only what a program has drawn into graphics memory stays there, and this keeps its handle.
 */
public class Drawable extends XResource {
    public final short width;
    public final short height;
    public final Visual visual;
    private final boolean graphics;
    private volatile ByteBuffer data;
    private long buffer;
    private Runnable onDrawListener;
    private Callback<Drawable> onDestroyListener;
    private boolean offscreen = false;

    static {
        System.loadLibrary("screen");
    }

    public Drawable(int id, int width, int height, Visual visual) {
        super(id);
        this.width = (short)width;
        this.height = (short)height;
        this.visual = visual;
        graphics = false;
    }

    private Drawable(int id, int width, int height, Visual visual, long buffer) {
        super(id);
        this.width = (short)width;
        this.height = (short)height;
        this.visual = visual;
        this.buffer = buffer;
        graphics = true;
    }

    /** Takes the picture that a program hands over through this socket. Returns null if there is none. */
    static Drawable receive(int id, int width, int height, Visual visual, int socket) {
        long buffer = receiveBuffer(socket);
        return buffer != 0 ? new Drawable(id, width, height, visual, buffer) : null;
    }

    /** The pixels, made when they are first needed. Null for a picture in graphics memory. */
    public synchronized ByteBuffer pixels() {
        if (data == null && !graphics) data = ByteBuffer.allocateDirect(Math.max(1, width) * Math.max(1, height) * 4).order(ByteOrder.LITTLE_ENDIAN);
        return data;
    }

    /** True once something was drawn. Until then a window shows what lies behind it. */
    public boolean hasPixels() {
        return data != null;
    }

    /** The AHardwareBuffer, or 0. */
    public synchronized long getBuffer() {
        return buffer;
    }

    /** Gives up this side's hold on the graphics memory. What is on the screen stays there. */
    public synchronized void release() {
        if (buffer != 0) releaseBuffer(buffer);
        buffer = 0;
    }

    public short getStride() {
        return width;
    }

    public Runnable getOnDrawListener() {
        return onDrawListener;
    }

    public void setOnDrawListener(Runnable onDrawListener) {
        this.onDrawListener = onDrawListener;
    }

    public Callback<Drawable> getOnDestroyListener() {
        return onDestroyListener;
    }

    public void setOnDestroyListener(Callback<Drawable> onDestroyListener) {
        this.onDestroyListener = onDestroyListener;
    }

    private void drawn() {
        if (onDrawListener != null) onDrawListener.run();
    }

    public void drawImage(short srcX, short srcY, short dstX, short dstY, short width, short height, byte depth, ByteBuffer data, short totalWidth, short totalHeight) {
        if (graphics) return;
        if (depth == 1) {
            drawBitmap(width, height, data, data.capacity(), this.width, this.height, pixels());
        }
        else if (depth == 24 || depth == 32) {
            copy(srcX, srcY, dstX, dstY, width, height, totalWidth, totalHeight, data, GraphicsContext.Function.COPY);
        }
        data.rewind();
        drawn();
    }

    public ByteBuffer getImage(short x, short y, short width, short height) {
        ByteBuffer result = ByteBuffer.allocateDirect(Math.max(0, width) * Math.max(0, height) * 4).order(ByteOrder.LITTLE_ENDIAN);
        if (data != null) {
            int left = Mathf.clamp(x, 0, this.width), top = Mathf.clamp(y, 0, this.height);
            int w = Math.min(width, this.width - left), h = Math.min(height, this.height - top);
            if (w > 0 && h > 0) copyArea(left, top, 0, 0, w, h, this.width, width, data, result, GraphicsContext.Function.COPY.ordinal());
        }
        return result;
    }

    public void copyArea(short srcX, short srcY, short dstX, short dstY, short width, short height, Drawable drawable) {
        copyArea(srcX, srcY, dstX, dstY, width, height, drawable, GraphicsContext.Function.COPY);
    }

    public void copyArea(short srcX, short srcY, short dstX, short dstY, short width, short height, Drawable drawable, GraphicsContext.Function gcFunction) {
        if (graphics || drawable.graphics) return;
        copy(srcX, srcY, dstX, dstY, width, height, drawable.width, drawable.height, drawable.pixels(), gcFunction);
        drawn();
    }

    /** Copies what lies within both, whatever a program asks for. */
    private void copy(int srcX, int srcY, int dstX, int dstY, int width, int height, int srcWidth, int srcHeight, ByteBuffer src, GraphicsContext.Function function) {
        int left = Math.max(0, Math.max(-srcX, -dstX)), top = Math.max(0, Math.max(-srcY, -dstY));
        srcX += left; dstX += left; width -= left;
        srcY += top; dstY += top; height -= top;
        width = Math.min(width, Math.min(srcWidth - srcX, this.width - dstX));
        height = Math.min(height, Math.min(srcHeight - srcY, this.height - dstY));
        if (width <= 0 || height <= 0 || src.capacity() < (long)srcWidth * (srcY + height) * 4) return;
        copyArea(srcX, srcY, dstX, dstY, width, height, srcWidth, this.width, src, pixels(), function.ordinal());
    }

    public void fillColor(int color) {
        fillRect(0, 0, width, height, color);
    }

    public void fillRect(int x, int y, int width, int height, int color) {
        if (graphics) return;
        int right = Math.min(x + width, this.width), bottom = Math.min(y + height, this.height);
        x = Math.max(x, 0);
        y = Math.max(y, 0);
        if (right > x && bottom > y) fillRect(x, y, right - x, bottom - y, color, this.width, pixels());
        drawn();
    }

    public void drawLines(int color, int lineWidth, short... points) {
        for (int i = 2; i < points.length; i += 2) {
            drawLine(points[i-2], points[i-1], points[i+0], points[i+1], color, (short)lineWidth);
        }
    }

    public void drawLine(int x0, int y0, int x1, int y1, int color, int lineWidth) {
        if (graphics || lineWidth > width || lineWidth > height) return;
        x0 = Mathf.clamp(x0, 0, width-lineWidth);
        y0 = Mathf.clamp(y0, 0, height-lineWidth);
        x1 = Mathf.clamp(x1, 0, width-lineWidth);
        y1 = Mathf.clamp(y1, 0, height-lineWidth);
        drawLine(x0, y0, x1, y1, color, lineWidth, width, pixels());
        drawn();
    }

    public void drawAlphaMaskedBitmap(byte foreRed, byte foreGreen, byte foreBlue, byte backRed, byte backGreen, byte backBlue, Drawable srcDrawable, Drawable maskDrawable) {
        if (graphics || srcDrawable.graphics || maskDrawable.graphics || srcDrawable.width != width || maskDrawable.width != width
            || srcDrawable.height != height || maskDrawable.height != height) return;
        drawAlphaMaskedBitmap(foreRed, foreGreen, foreBlue, backRed, backGreen, backBlue, width * height, srcDrawable.pixels(), maskDrawable.pixels(), pixels());
        drawn();
    }

    public void setOffscreen(boolean offscreen) {
        this.offscreen = offscreen;
    }

    public boolean isOffscreen() {
        return this.offscreen;
    }

    private static native void drawBitmap(int width, int height, ByteBuffer src, int length, int dstStride, int dstHeight, ByteBuffer dst);
    private static native void copyArea(int srcX, int srcY, int dstX, int dstY, int width, int height, int srcStride, int dstStride, ByteBuffer src, ByteBuffer dst, int function);
    private static native void fillRect(int x, int y, int width, int height, int color, int stride, ByteBuffer dst);
    private static native void drawLine(int x0, int y0, int x1, int y1, int color, int lineWidth, int stride, ByteBuffer dst);
    private static native void drawAlphaMaskedBitmap(byte foreRed, byte foreGreen, byte foreBlue, byte backRed, byte backGreen, byte backBlue, int pixels, ByteBuffer src, ByteBuffer mask, ByteBuffer dst);
    private static native long receiveBuffer(int socket);
    private static native void releaseBuffer(long buffer);
}
