/*
 * Shared memory between the programs of Windows and the display server of the app. Android has forbidden what Linux has for
 * that, so these functions take its place, and the app hands out the memory (com.winlator.cmod.sysvshm). Every program of
 * Wine gets this library before all others. It has the name by which some of the libraries beside Wine ask for it:
 * libandroid-sysvshm.so.
 */
#include <errno.h>
#include <linux/types.h>
#include <linux/ashmem.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/shm.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <string.h>
#include <unistd.h>

enum { MAKE, OPEN, DELETE };

/* What this program has open. */
struct piece { struct piece *next; void *at; size_t size; };
static struct piece *pieces;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;

/* One question to the app. Returns its answer, for OPEN a file descriptor, or -1. */
static int ask(char what, uint32_t value)
{
    struct sockaddr_un app = {.sun_family = AF_UNIX};
    const char *path = getenv("ANDROID_SYSVSHM_SERVER");
    char question[5] = {what}, room[CMSG_SPACE(sizeof(int))] = {0};
    int answer = -1, line;
    ssize_t n;
    if (!path || strlen(path) >= sizeof app.sun_path) return -1;
    strcpy(app.sun_path, path);
    memcpy(question + 1, &value, sizeof value);
    if ((line = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0)) < 0) return -1;
    while ((n = connect(line, (struct sockaddr *)&app, sizeof app)) && errno == EINTR) {}
    if (!n) while ((n = send(line, question, sizeof question, MSG_NOSIGNAL)) < 0 && errno == EINTR) {}
    if (n == sizeof question && what == MAKE) {
        while ((n = recv(line, &answer, sizeof answer, MSG_WAITALL)) < 0 && errno == EINTR) {}
        if (n != sizeof answer) answer = -1;
    } else if (n == sizeof question && what == OPEN) {
        char byte;
        struct iovec text = {&byte, 1};
        struct msghdr message = {.msg_iov = &text, .msg_iovlen = 1, .msg_control = room, .msg_controllen = sizeof room};
        while ((n = recvmsg(line, &message, MSG_CMSG_CLOEXEC)) < 0 && errno == EINTR) {}
        struct cmsghdr *with = n == 1 ? CMSG_FIRSTHDR(&message) : NULL;
        if (with && with->cmsg_level == SOL_SOCKET && with->cmsg_type == SCM_RIGHTS) memcpy(&answer, CMSG_DATA(with), sizeof answer);
    } else if (n == sizeof question) answer = 0;
    close(line);
    return answer;
}

int shmget(key_t key, size_t size, int flags)
{
    (void)flags;
    int id = key == IPC_PRIVATE && size && size <= INT32_MAX ? ask(MAKE, (uint32_t)size) : -1;
    if (id > 0) return id;
    errno = ENOMEM;
    return -1;
}

void *shmat(int id, const void *at, int flags)
{
    (void)at;
    int file = ask(OPEN, (uint32_t)id);
    struct stat about;
    struct piece *piece = NULL;
    void *place = MAP_FAILED;
    if (file >= 0) {
        int size = ioctl(file, ASHMEM_GET_SIZE, NULL);
        if (size <= 0) size = fstat(file, &about) ? 0 : (int)about.st_size;
        if (size > 0 && (piece = malloc(sizeof *piece)))
            place = mmap(NULL, piece->size = (size_t)size, PROT_READ | (flags & SHM_RDONLY ? 0 : PROT_WRITE), MAP_SHARED, file, 0);
        close(file);
    }
    if (place == MAP_FAILED) {
        free(piece);
        errno = EINVAL;
        return (void *)-1;
    }
    piece->at = place;
    pthread_mutex_lock(&lock);
    piece->next = pieces;
    pieces = piece;
    pthread_mutex_unlock(&lock);
    return place;
}

int shmdt(const void *at)
{
    pthread_mutex_lock(&lock);
    struct piece **place = &pieces, *piece;
    while (*place && (*place)->at != at) place = &(*place)->next;
    if ((piece = *place)) *place = piece->next;
    pthread_mutex_unlock(&lock);
    if (!piece) {
        errno = EINVAL;
        return -1;
    }
    munmap(piece->at, piece->size);
    free(piece);
    return 0;
}

/* Only the wish to delete it. What is open stays usable, as it should. */
int shmctl(int id, int what, struct shmid_ds *about)
{
    (void)about;
    if (what == IPC_RMID) return ask(DELETE, (uint32_t)id) < 0 ? -1 : 0;
    errno = EINVAL;
    return -1;
}

/* The same by the names that Termux has given them, which some of the libraries use. */
int libandroid_shmget(key_t key, size_t size, int flags) __attribute__((alias("shmget")));
void *libandroid_shmat(int id, const void *at, int flags) __attribute__((alias("shmat")));
int libandroid_shmdt(const void *at) __attribute__((alias("shmdt")));
int libandroid_shmctl(int id, int what, struct shmid_ds *about) __attribute__((alias("shmctl")));
