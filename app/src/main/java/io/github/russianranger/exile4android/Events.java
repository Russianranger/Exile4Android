package io.github.russianranger.exile4android;

import java.io.InterruptedIOException;

/** What a long task tells the screen, and how it learns that the user cancelled it. */
interface Events {
    void status(String text);
    void detail(String note);
    /** Only for the screen. Changes too often for the task history. */
    void progress(String text,boolean frames);
    void check()throws InterruptedIOException;
}
