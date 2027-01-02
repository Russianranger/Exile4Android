package io.github.russianranger.exile4android;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.view.Surface;
import com.winlator.cmod.xserver.Bitmask;
import com.winlator.cmod.xserver.Cursor;
import com.winlator.cmod.xserver.Drawable;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.Screen;
import com.winlator.cmod.xserver.Window;
import com.winlator.cmod.xserver.WindowAttributes;
import com.winlator.cmod.xserver.WindowManager;
import com.winlator.cmod.xserver.XLock;
import com.winlator.cmod.xserver.XResource;
import com.winlator.cmod.xserver.XResourceManager;
import com.winlator.cmod.xserver.XServer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Puts the windows of the display server on the screen of the device. A picture of the game goes to Android's compositor at
 * once, from the thread that hears about it. Everything else is collected for a moment and done on a thread of its own.
 */
final class Compositor implements Screen, WindowManager.OnWindowModificationListener, XResourceManager.OnResourceLifecycleListener,
        Pointer.OnPointerMotionListener {
    private record Copy(Window target, int x, int y) {}
    /** Seven numbers for each window: its own, its place, and the part of it that can be seen. */
    private static final int NUMBERS = 7, MOMENT = 8;
    private final XServer server;
    private final HandlerThread thread = new HandlerThread("screen", Process.THREAD_PRIORITY_DISPLAY);
    private final Handler handler;
    /** Windows with something new that was drawn in ordinary memory. Also the lock for these fields. */
    private final Set<Window> drawn = new HashSet<>();
    private final Map<Window, Copy> copies = new HashMap<>();
    private boolean placing, drawing, pointing;
    private boolean pointerShown;
    private Drawable pointerImage;
    /** Where the pictures of the game are counted. */
    private volatile Meter meter;
    private int[] list = new int[NUMBERS * 16];
    private int count;

    static { System.loadLibrary("screen"); }

    Compositor(XServer server) {
        this.server = server;
        start();
        thread.start();
        handler = new Handler(thread.getLooper());
        server.setScreen(this);
        server.windowManager.addOnWindowModificationListener(this);
        server.windowManager.addOnResourceLifecycleListener(this);
        server.pointer.addOnPointerMotionListener(this);
    }

    /** Where the windows appear: in the middle of this surface, as large as their shape allows. Null when nobody can see them. */
    void show(Surface surface, int width, int height) {
        float scale = scale(width, height);
        int w = server.screenInfo.width, h = server.screenInfo.height;
        surface(surface, w, h, (width - w * scale) / 2, (height - h * scale) / 2, scale);
    }

    float scale(int width, int height) {
        return Math.min((float) width / server.screenInfo.width, (float) height / server.screenInfo.height);
    }

    /** The game shows this many pictures in a second, so the display need not be faster. */
    void expect(int rate) { rate(rate); }

    void counts(Meter meter) { this.meter = meter; }

    void showPointer(boolean shown) {
        synchronized (drawn) {
            if (pointerShown == shown) return;
            pointerShown = shown;
        }
        pointerChanged();
    }

    void stop() {
        surface(null, 0, 0, 0, 0, 1);
        thread.quitSafely();
    }

    @Override public void present(Window window, Drawable picture, long notBefore, Runnable idle) {
        long buffer = picture.getBuffer();
        if (buffer == 0) {
            window.getContent().copyArea((short) 0, (short) 0, (short) 0, (short) 0, picture.width, picture.height, picture);
            idle.run();
            return;
        }
        Meter counter = meter;
        if (counter != null) counter.picture();
        // What was drawn in this window before is old now.
        synchronized (drawn) { drawn.remove(window); }
        present(window.id, buffer, notBefore, idle);
    }

    @Override public void copied(Window source, Window target, short x, short y) {
        Copy copy = new Copy(target, x, y);
        synchronized (drawn) { if (copy.equals(copies.put(source, copy))) return; }
        placeChanged();
    }

    @Override public void redirected(Window window) {
        synchronized (drawn) { copies.remove(window); }
        placeChanged();
    }

    @Override public void onUpdateWindowContent(Window window) {
        synchronized (drawn) {
            drawn.add(window);
            if (drawing) return;
            drawing = true;
        }
        handler.postDelayed(this::draw, MOMENT);
    }

    @Override public void onMapWindow(Window window) {
        drawAgain(window);
        placeChanged();
    }

    private void drawAgain(Window window) {
        if (window.getContent() != null && window.getContent().hasPixels()) onUpdateWindowContent(window);
        for (Window child : window.getChildren()) drawAgain(child);
    }

    @Override public void onUnmapWindow(Window window) { placeChanged(); }
    @Override public void onChangeWindowZOrder(Window.StackMode mode, Window window, Window sibling) { placeChanged(); }
    @Override public void onUpdateWindowGeometry(Window window, boolean resized) { placeChanged(); }
    @Override public void onReparentWindow(Window window, Window parent, short x, short y) { placeChanged(); }
    @Override public void onUpdateWindowAttributes(Window window, Bitmask mask) { if (mask.isSet(WindowAttributes.FLAG_CURSOR)) pointerChanged(); }
    @Override public void onPointerMove(short x, short y) { pointerChanged(); }

    @Override public void onFreeResource(XResource resource) {
        if (!(resource instanceof Window window)) return;
        synchronized (drawn) {
            drawn.remove(window);
            copies.remove(window);
            copies.values().removeIf(copy -> copy.target == window);
        }
        remove(window.id);
        placeChanged();
    }

    private void placeChanged() {
        synchronized (drawn) {
            if (placing) return;
            placing = true;
        }
        handler.post(this::place);
    }

    private void place() {
        synchronized (drawn) { placing = false; }
        count = 0;
        try (XLock ignored = server.lock(XServer.Lockable.WINDOW_MANAGER)) {
            add(server.windowManager.rootWindow, 0, 0, 0, 0, server.screenInfo.width, server.screenInfo.height, false);
        }
        place(list, count);
        pointerChanged();
    }

    /** A window and what lies in it, each cut off where the window around it ends. */
    private void add(Window window, int x, int y, int left, int top, int right, int bottom, boolean copied) {
        left = Math.max(left, x);
        top = Math.max(top, y);
        right = Math.min(right, x + window.getWidth());
        bottom = Math.min(bottom, y + window.getHeight());
        // What a program draws off the screen appears only where it is copied to.
        if (left >= right || top >= bottom || window.isCompositeRedirected() != copied) return;
        if (window.isInputOutput()) {
            if ((count + 1) * NUMBERS > list.length) list = Arrays.copyOf(list, list.length * 2);
            int at = count++ * NUMBERS;
            list[at] = window.id;
            list[at + 1] = x;
            list[at + 2] = y;
            list[at + 3] = left - x;
            list[at + 4] = top - y;
            list[at + 5] = right - x;
            list[at + 6] = bottom - y;
        }
        for (Window child : window.getChildren()) {
            if (child.attributes.isMapped()) add(child, x + child.getX(), y + child.getY(), left, top, right, bottom, false);
        }
        Map<Window, Copy> here = Map.of();
        synchronized (drawn) { if (!copies.isEmpty()) here = new HashMap<>(copies); }
        for (Map.Entry<Window, Copy> entry : here.entrySet()) {
            Copy copy = entry.getValue();
            if (copy.target == window && entry.getKey() != window) add(entry.getKey(), x + copy.x, y + copy.y, left, top, right, bottom, true);
        }
    }

    private void draw() {
        Window[] windows;
        synchronized (drawn) {
            drawing = false;
            windows = drawn.toArray(new Window[0]);
        }
        for (Window window : windows) {
            Drawable content = window.getContent();
            // The lock is for the order: a newer picture of the game must not be covered by this.
            synchronized (drawn) {
                if (drawn.remove(window) && content != null && content.hasPixels() && window.getMapState() == Window.MapState.VIEWABLE) {
                    draw(window.id, content.pixels(), content.width, content.height, false);
                }
            }
        }
    }

    private void pointerChanged() {
        synchronized (drawn) {
            if (pointing) return;
            pointing = true;
        }
        handler.postDelayed(this::point, MOMENT);
    }

    private void point() {
        boolean shown;
        synchronized (drawn) {
            pointing = false;
            shown = pointerShown;
        }
        Cursor cursor = null;
        for (Window window = server.inputDeviceManager.getPointWindow(); window != null && cursor == null; window = window.getParent()) {
            cursor = window.attributes.getCursor();
        }
        Drawable image = cursor == null ? arrow() : cursor.isVisible() ? cursor.cursorImage : null;
        if (!shown || image == null) {
            if (pointerImage != null) pointer(0, 0, 0, 0, false);
            pointerImage = null;
            return;
        }
        if (image != pointerImage) draw(0, image.pixels(), image.width, image.height, true);
        pointerImage = image;
        int x = server.pointer.getX() - (cursor != null ? cursor.hotSpotX : 0), y = server.pointer.getY() - (cursor != null ? cursor.hotSpotY : 0);
        pointer(x, y, image.width, image.height, true);
    }

    private Drawable arrow;

    /** For the moments in which no window has given the pointer a shape: a white arrow with a dark edge. */
    private Drawable arrow() {
        if (arrow != null) return arrow;
        arrow = new Drawable(0, 13, 20, server.pixmapManager.visual);
        ByteBuffer pixels = arrow.pixels().duplicate().order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < 18; y++) {
            int width = y < 13 ? y : 17 - y;
            for (int x = 0; x <= width; x++) pixels.putInt((y * 13 + x) * 4, x == 0 || x == width || y == 17 ? 0xff202020 : 0xffffffff);
        }
        return arrow;
    }

    private static native void start();
    private static native void surface(Surface surface, int width, int height, float left, float top, float scale);
    private static native void rate(float pictures);
    private static native void place(int[] list, int count);
    private static native void present(int window, long buffer, long notBefore, Runnable idle);
    private static native void draw(int window, ByteBuffer pixels, int width, int height, boolean clear);
    private static native void pointer(int x, int y, int width, int height, boolean visible);
    private static native void remove(int window);
}
