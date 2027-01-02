/*
 * Loaded into the programs of Wine before anything else. One of them has the SDL library, which looks for controllers where
 * Linux has them, in /dev/input. An Android app may not look there. So this leads it to a socket of the app, which sends the
 * same events as Linux would and takes the wishes for vibration. E4A_PAD names the folder with that socket, event0.
 *
 * Without anybody to wake it, SDL looks for news a thousand times a second. This lets it sleep until there are some.
 */
#define _GNU_SOURCE
#define BIONIC_IOCTL_NO_SIGNEDNESS_OVERLOAD
#include <dirent.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <poll.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/inotify.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

#define DEVICES "/dev/input"
#define REAL(name) ({ static __typeof__(&name) real; if (!real) real = (__typeof__(&name))dlsym(RTLD_NEXT, #name); real; })

static int pad = -1;      /* The open socket that SDL listens to. */

static const char *led(const char *path, char *other, size_t size)
{
    const char *place = getenv("E4A_PAD");
    if (!place || !path || strncmp(path, DEVICES, sizeof DEVICES - 1)) return path;
    snprintf(other, size, "%s%s", place, path + sizeof DEVICES - 1);
    return other;
}

static int call(const char *path)
{
    struct sockaddr_un to = {.sun_family = AF_UNIX};
    int line = socket(AF_UNIX, SOCK_SEQPACKET | SOCK_CLOEXEC, 0);
    if (line < 0 || strlen(path) >= sizeof to.sun_path) return -1;
    strcpy(to.sun_path, path);
    if (connect(line, (struct sockaddr *)&to, sizeof to) == 0) return pad = line;
    syscall(SYS_close, line);
    return -1;
}

int open(const char *path, int flags, ...)
{
    char other[200];
    mode_t mode = 0;
    if (flags & O_CREAT || (flags & O_TMPFILE) == O_TMPFILE) {
        va_list more;
        va_start(more, flags);
        mode = (mode_t)va_arg(more, int);
        va_end(more);
    }
    const char *real = led(path, other, sizeof other);
    if (real != path && path[sizeof DEVICES - 1] == '/') return call(real);
    return REAL(open)(real, flags, mode);
}

int stat(const char *path, struct stat *about)
{
    char other[200];
    return REAL(stat)(led(path, other, sizeof other), about);
}

int scandir(const char *path, struct dirent ***list, int (*wanted)(const struct dirent *), int (*order)(const struct dirent **, const struct dirent **))
{
    char other[200];
    return REAL(scandir)(led(path, other, sizeof other), list, wanted, order);
}

int inotify_add_watch(int line, const char *path, uint32_t events)
{
    char other[200];
    return REAL(inotify_add_watch)(line, led(path, other, sizeof other), events);
}

static void have(char *bits, size_t size, int bit)
{
    if ((size_t)bit / 8 < size) bits[bit / 8] |= (char)(1 << bit % 8);
}

/* What SDL asks a controller about itself. The answers are those of a controller for an Xbox. */
static int ask(int line, unsigned request, void *answer)
{
    static const int buttons[] = {BTN_A, BTN_B, BTN_X, BTN_Y, BTN_TL, BTN_TR, BTN_SELECT, BTN_START, BTN_THUMBL, BTN_THUMBR};
    static const int axes[] = {ABS_X, ABS_Y, ABS_RX, ABS_RY, ABS_GAS, ABS_BRAKE, ABS_HAT0X, ABS_HAT0Y};
    unsigned number = _IOC_NR(request), size = _IOC_SIZE(request);
    if (_IOC_TYPE(request) == 'j') return errno = EINVAL, -1;
    if (request == EVIOCSFF) {
        /* The app keeps it, and plays it when the event for that comes. */
        struct ff_effect *wish = answer;
        unsigned short strong = wish->u.rumble.strong_magnitude, weak = wish->u.rumble.weak_magnitude;
        if (wish->type != FF_RUMBLE) return errno = EINVAL, -1;
        wish->id = 0;
        unsigned short told[4] = {0x4645, strong, weak, wish->replay.length};
        send(line, told, sizeof told, MSG_DONTWAIT | MSG_NOSIGNAL);
        return 0;
    }
    if (_IOC_DIR(request) != _IOC_READ) return 0;
    memset(answer, 0, size);
    if (number == _IOC_NR(EVIOCGVERSION)) *(int *)answer = EV_VERSION;
    else if (number == _IOC_NR(EVIOCGID)) *(struct input_id *)answer = (struct input_id){BUS_USB, 0x1234, 0x5678, 0x110};
    else if (number == _IOC_NR(EVIOCGNAME(0))) return snprintf(answer, size, "Generic HID Gamepad 0");
    else if (number == _IOC_NR(EVIOCGEFFECTS)) *(int *)answer = 1;
    else if (number == _IOC_NR(EVIOCGBIT(0, 0))) have(answer, size, EV_SYN), have(answer, size, EV_KEY), have(answer, size, EV_ABS), have(answer, size, EV_FF);
    else if (number == _IOC_NR(EVIOCGBIT(EV_KEY, 0))) for (size_t i = 0; i < sizeof buttons / sizeof *buttons; i++) have(answer, size, buttons[i]);
    else if (number == _IOC_NR(EVIOCGBIT(EV_ABS, 0))) for (size_t i = 0; i < sizeof axes / sizeof *axes; i++) have(answer, size, axes[i]);
    else if (number == _IOC_NR(EVIOCGBIT(EV_FF, 0))) have(answer, size, FF_RUMBLE);
    else if (number >= _IOC_NR(EVIOCGABS(0)) && number <= _IOC_NR(EVIOCGABS(ABS_MAX))) {
        struct input_absinfo *about = answer;
        int axis = (int)(number - _IOC_NR(EVIOCGABS(0)));
        about->maximum = axis == ABS_HAT0X || axis == ABS_HAT0Y ? 1 : axis == ABS_GAS || axis == ABS_BRAKE ? 255 : 32767;
        about->minimum = axis == ABS_GAS || axis == ABS_BRAKE ? 0 : -about->maximum;
    }
    return (int)size;
}

int ioctl(int line, int request, ...)
{
    va_list more;
    va_start(more, request);
    void *answer = va_arg(more, void *);
    va_end(more);
    if (pad >= 0 && (_IOC_TYPE((unsigned)request) == 'E' || _IOC_TYPE((unsigned)request) == 'j')) {
        struct sockaddr_un from;
        socklen_t size = sizeof from;
        /* SDL opens the same controller twice, first to look at it. */
        if (getpeername(line, (struct sockaddr *)&from, &size) == 0 && from.sun_family == AF_UNIX) return ask(line, (unsigned)request, answer);
    }
    return (int)syscall(SYS_ioctl, line, request, answer);
}

int nanosleep(const struct timespec *wanted, struct timespec *left)
{
    static _Thread_local int vain;
    if (pad >= 0 && wanted && wanted->tv_sec == 0 && wanted->tv_nsec <= 1000000 && vain < 3) {
        struct pollfd news = {pad, POLLIN, 0};
        /* If it does not take what there is, it is not SDL that asks. */
        if (REAL(poll)(&news, 1, 16) > 0) vain++;
        else vain = 0;
        if (left) *left = (struct timespec){0, 0};
        return 0;
    }
    vain = 0;
    return REAL(nanosleep)(wanted, left);
}
