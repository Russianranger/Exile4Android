/*
 * Android's phones have a device for shared memory, /dev/ashmem. The kernels of most servers do not, so Android in a
 * container has none either. Winlator then takes another way, and closes the same memory twice there: once when Java
 * tidies up, and once more later, when the number may already belong to something else. That ends the game. This gives
 * Winlator what it finds on a phone. It goes before Winlator's own libraries, see real_winlator.sh.
 */
#include <stdarg.h>

#define NULL ((void *)0)
typedef unsigned long size_t;
extern int *__errno(void);

static long call(long number, long a, long b, long c, long d)
{
    register long x8 __asm__("x8") = number, x0 __asm__("x0") = a, x1 __asm__("x1") = b, x2 __asm__("x2") = c, x3 __asm__("x3") = d;
    __asm__ volatile("svc 0" : "+r"(x0) : "r"(x8), "r"(x1), "r"(x2), "r"(x3) : "memory", "cc");
    if ((unsigned long)x0 < -4095ul) return x0;
    *__errno() = (int)-x0;
    return -1;
}

static int ashmem(const char *path)
{
    const char *name = "/dev/ashmem";
    while (*name && *name == *path) name++, path++;
    return *name == *path;
}

static int do_open(const char *path, int flags, int mode)
{
    if (path && ashmem(path)) return (int)call(279 /* memfd_create */, (long)"ashmem", 0, 0, 0);
    return (int)call(56 /* openat */, -100, (long)path, flags | 0400000 /* O_LARGEFILE */, mode);
}

int open(const char *path, int flags, ...)
{
    int mode = 0;
    if (flags & (0100 | 020040000)) {   /* O_CREAT, O_TMPFILE */
        va_list rest;
        va_start(rest, flags);
        mode = va_arg(rest, int);
        va_end(rest);
    }
    return do_open(path, flags, mode);
}

int __open_2(const char *path, int flags) { return do_open(path, flags, 0); }

int ioctl(int file, int request, ...)
{
    va_list rest;
    va_start(rest, request);
    long value = va_arg(rest, long);
    va_end(rest);
    if ((request >> 8 & 255) == 0x77) {   /* A question for ashmem */
        struct { unsigned long skipped[6], size, more[9]; } about;   /* struct stat */
        switch (request & 255) {
        case 1: return 0;   /* the name */
        case 3: return (int)call(46 /* ftruncate */, file, value, 0, 0);
        case 4: return call(80 /* fstat */, file, (long)&about, 0, 0) ? -1 : (int)about.size;
        }
    }
    return (int)call(29, file, request, value, 0);
}
