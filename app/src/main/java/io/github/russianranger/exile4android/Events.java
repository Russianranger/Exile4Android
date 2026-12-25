package io.github.russianranger.exile4android;

import java.io.InterruptedIOException;

/** What a long task tells the screen, and how it learns that the user cancelled it. */
interface Events {
    void status(String text);
    void detail(String note);
    /** Only for the screen. Changes too often for the task history. */
    void progress(String text,boolean frames);
    void check()throws InterruptedIOException;
    /** Called several times a second during long work with the game folder. Can end it for a reason of its own. */
    default void look()throws Stop {}
}
