package io.github.russianranger.exile4android;

import java.io.IOException;

/** Work ended early for a reason that the message explains to the user. */
final class Stop extends IOException {
    Stop(String reason){super(reason);}
}
