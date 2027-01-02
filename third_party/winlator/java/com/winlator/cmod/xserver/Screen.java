package com.winlator.cmod.xserver;

/** What shows the windows of an {@link XServer}. Written for Exile4Android, in place of Winlator's own renderers. */
public interface Screen {
    /**
     * Shows a picture that a program has drawn into graphics memory.
     *
     * @param notBefore the earliest time at which the program gets the memory back, by {@link System#nanoTime()}
     * @param idle      runs once, on any thread, when nobody reads the memory any more and that time has come
     */
    void present(Window window, Drawable picture, long notBefore, Runnable idle);

    /** A program has copied a window that it draws off the screen into another one, at this place. */
    void copied(Window source, Window target, short x, short y);

    /** A program draws this window off the screen, or no longer does. */
    void redirected(Window window);
}
