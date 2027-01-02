# The display server

Wine on Android draws like Wine on Linux: it is a client of an X server. This one is from Winlator, written by BrunoSX and
continued by StevenMXZ and others, under the MIT license in `LICENSE`. It is the Java part and the C part of it from
[Winlator-Ludashi](https://github.com/StevenMXZ/Winlator-Ludashi), version 5.0, commit
`1042ba5d2444900068b14137bf93a4ed6689cdd4`. Nothing in here comes from version 5.1 or later, whose app has another license.

The packages keep their names, so that a file can be compared with its original. What is different here:

**Left out.** Everything around the server: the renderer with OpenGL, the views, the input controls, and the library
`androidx`. The native library is called `screen`, because it also holds `native/compositor.cpp` of this app.

**The way to the screen.** `xserver/Screen.java` is new. The server tells it about every new picture, and this app gives the
picture to Android's compositor.

- A `Drawable` has ordinary memory only once somebody draws in it. A picture of the graphics layer stays the hardware buffer
  that it is. Both are given back at once when the program is done with them.
- The Present extension keeps the limit of frames per second: each window gets the time before which its next picture should
  not replace the last one. It tells the program that a picture is free when the display has stopped using it.
- A program that waits for a fence of the Sync extension sleeps meanwhile. It was a loop that kept a core busy.
- The Composite extension tells the screen which windows are drawn aside, and where they are copied to.

**Shared memory.** Each attachment is a mapping of its own, `memfd` takes over where a device has no `ashmem`, and everything is
behind one lock. The other side of it is `native/memory.c`.

**Faults that are gone.**

- All connections shared one list of events, so one of them could take what was meant for another. This is the likely reason
  why a program sometimes did not start. A signal in the wrong moment ended the whole server.
- A request with a fault in it ended the app. Now the program gets the error, as the protocol wants.
- Requests that the server does not know were not skipped as a whole. GrabServer and UngrabServer sent answers that nobody
  expects.
- The list of keys was sent by half, and keys from 128 on had negative numbers.
- Drawing checks its borders.
- The path of a socket can only have 107 characters, and longer ones were cut off without a word.
