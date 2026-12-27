/*
 * Runs beside the game inside Winlator, without a window. It tells the app that the game runs and how it ended, what it
 * costs, and closes it when the app asks. The app cannot see into Winlator, but both see the game folder.
 *
 * It starts nothing and holds nothing: if this program fails, the game goes on without it. "watch.exe check" does something
 * else, see check.c.
 *
 *   game.status   one line, replaced every ten seconds:
 *                 wait                        looking for the game
 *                 none                        it did not start
 *                 run <s> <cpu ms> <MB> <%>   it runs. The last one says how much of a core its busiest thread has used
 *                                             since the line before. That is missing in the first two lines
 *                 crash <s> <cpu ms> <MB>     it has crashed, and Wine still shows that
 *                 end <s> <cpu ms> <MB> <exit code, hexadecimal>
 *   game.close    from the app: close the game, also one that is only just starting. The app deletes it before a start.
 *   game.settings how the game has left its settings for picture, sound and network. Nothing else of that file leaves
 *                 Winlator, because it also holds the saved login.
 *   game.lock     locked for as long as this program lives, also while Winlator has frozen everything. So the app can tell a
 *                 game that waits from one that is gone, after Winlator's own Exit for example.
 */
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <psapi.h>
#include <stdlib.h>
#include <string.h>
#include <tlhelp32.h>
#include "check.h"

static const WCHAR GAME[] = L"Game.patched.exe", DEBUGGER[] = L"winedbg.exe";
#define LOOK 1000   /* milliseconds between two looks */
#define TELL 10     /* looks between two status lines */

/* The processor time of the game, in units of 100 ns. Wine only tells it for each thread, and forgets those that ended. */
static struct { DWORD id; ULONGLONG used; } threads[1024];
static ULONGLONG used;
static char busiest[16];   /* For the status line. A thread that fills its core is what the whole game waits for. */

static ULONGLONG whole(FILETIME t) { return (ULONGLONG)t.dwHighDateTime << 32 | t.dwLowDateTime; }

static void count(DWORD process)
{
    static ULONGLONG counted;
    ULONGLONG most = 0, since = GetTickCount64() - counted;
    THREADENTRY32 e = {.dwSize = sizeof e};
    HANDLE all = CreateToolhelp32Snapshot(TH32CS_SNAPTHREAD, 0);
    if (all == INVALID_HANDLE_VALUE) return;
    for (BOOL more = Thread32First(all, &e); more; more = Thread32Next(all, &e)) {
        FILETIME created, ended, kernel, user;
        HANDLE thread = e.th32OwnerProcessID == process ? OpenThread(THREAD_QUERY_INFORMATION, FALSE, e.th32ThreadID) : NULL;
        if (!thread) continue;
        if (GetThreadTimes(thread, &created, &ended, &kernel, &user)) {
            ULONGLONG now = whole(kernel) + whole(user);
            int i = 0;
            while (i < 1023 && threads[i].id && threads[i].id != e.th32ThreadID) i++;
            /* An ID can come back for a new thread, which has used less than the old one. */
            if (threads[i].id != e.th32ThreadID || now < threads[i].used) threads[i].used = 0;
            used += now - threads[i].used;
            if (now - threads[i].used > most) most = now - threads[i].used;
            threads[i].id = e.th32ThreadID;
            threads[i].used = now;
        }
        CloseHandle(thread);
    }
    CloseHandle(all);
    if (counted && since) wsprintfA(busiest, " %u", (DWORD)min(most / 100 / since, 100));
    counted += since;
}

static void tell(const char *kind, HANDLE game, ULONGLONG since, const char *more)
{
    char line[160];
    DWORD written;
    PROCESS_MEMORY_COUNTERS m = {.cb = sizeof m};
    if (game) {
        GetProcessMemoryInfo(game, &m, sizeof m);
        wsprintfA(line, "%s %u %u %u%s\r\n", kind, (DWORD)((GetTickCount64() - since) / 1000), (DWORD)(used / 10000),
                  (DWORD)(m.WorkingSetSize >> 20), more);
    } else wsprintfA(line, "%s\r\n", kind);
    /* The app must never read half a line, so the new file takes the place of the old one. */
    HANDLE out = CreateFileW(L"game.status.new", GENERIC_WRITE, FILE_SHARE_READ, NULL, CREATE_ALWAYS, 0, NULL);
    if (out == INVALID_HANDLE_VALUE) return;
    WriteFile(out, line, lstrlenA(line), &written, NULL);
    CloseHandle(out);
    MoveFileExW(L"game.status.new", L"game.status", MOVEFILE_REPLACE_EXISTING);
}

static void hold(void)
{
    OVERLAPPED start = {0};
    HANDLE lock = CreateFileW(L"game.lock", GENERIC_READ | GENERIC_WRITE, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE,
                              NULL, OPEN_ALWAYS, 0, NULL);
    /* The app tries the lock now and then, and has it for a moment. */
    for (int i = 0; i < 20 && lock != INVALID_HANDLE_VALUE; i++, Sleep(50))
        if (LockFileEx(lock, LOCKFILE_EXCLUSIVE_LOCK | LOCKFILE_FAIL_IMMEDIATELY, 0, 1, 0, &start)) return;
}

/* A program with this name, of this parent if one is given. */
static DWORD find(const WCHAR *name, DWORD parent)
{
    PROCESSENTRY32W e = {.dwSize = sizeof e};
    DWORD id = 0;
    HANDLE all = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (all == INVALID_HANDLE_VALUE) return 0;
    for (BOOL more = Process32FirstW(all, &e); more && !id; more = Process32NextW(all, &e))
        if (!lstrcmpiW(e.szExeFile, name) && (!parent || parent == e.th32ParentProcessID)) id = e.th32ProcessID;
    CloseHandle(all);
    return id;
}

static void end(DWORD id)
{
    HANDLE program = OpenProcess(PROCESS_TERMINATE | SYNCHRONIZE, FALSE, id);
    if (program) TerminateProcess(program, 1), WaitForSingleObject(program, 2000), CloseHandle(program);
}

/* Waits up to so many looks for the game, and opens it. */
static HANDLE await(DWORD *id, int looks)
{
    HANDLE game = NULL;
    for (int look = 0; look < looks && !game; look++) {
        if (look) Sleep(LOOK);
        if ((*id = find(GAME, 0))) game = OpenProcess(SYNCHRONIZE | PROCESS_QUERY_INFORMATION | PROCESS_VM_READ | PROCESS_TERMINATE, FALSE, *id);
    }
    return game;
}

/*
 * Winlator closes when no program is left that began after its own starter. It counts Wine's services as well, and those
 * stay for good, so the player would be left with an empty desktop. Two of them always begin later, and in a new container
 * others can. This ends them if nothing else is open. Otherwise it says so, and watch_left.log names the programs.
 */
static BOOL others(void)
{
    static const WCHAR *const services[] = {L"rpcss.exe", L"tabtip.exe", L"services.exe", L"winedevice.exe", L"plugplay.exe", L"svchost.exe", L"conhost.exe"};
    DWORD starter = find(L"winhandler.exe", 0), found[16], written;
    PROCESSENTRY32W e = {.dwSize = sizeof e};
    int count = 0;
    HANDLE log = NULL, all = starter ? CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0) : INVALID_HANDLE_VALUE;
    DeleteFileW(L"watch_left.log");
    if (all == INVALID_HANDLE_VALUE) return FALSE;
    for (BOOL more = Process32FirstW(all, &e); more; more = Process32NextW(all, &e)) {
        unsigned i = 0;
        char name[MAX_PATH * 3 + 2];
        if (e.th32ProcessID <= starter || e.th32ProcessID == GetCurrentProcessId()) continue;
        while (i < sizeof services / sizeof *services && lstrcmpiW(e.szExeFile, services[i])) i++;
        if (i < sizeof services / sizeof *services) {
            if (count < 16) found[count++] = e.th32ProcessID;
            continue;
        }
        if (!log) log = CreateFileW(L"watch_left.log", GENERIC_WRITE, FILE_SHARE_READ, NULL, CREATE_ALWAYS, 0, NULL);
        if ((i = WideCharToMultiByte(CP_UTF8, 0, e.szExeFile, -1, name, MAX_PATH * 3, NULL, NULL))) {
            name[i - 1] = '\r', name[i] = '\n';
            WriteFile(log, name, i + 1, &written, NULL);
        }
    }
    CloseHandle(all);
    if (log) CloseHandle(log);   /* Also if the file could not be made. */
    else while (count) end(found[--count]);
    return log != NULL;
}

/* What the game has started may need some seconds more. What the player has started stays open, and so does Winlator. */
static void leave(void)
{
    for (int look = 0; others() && look < 10; look++) Sleep(LOOK);
}

static void settings(void)
{
    static const char *const wanted[] = {"[DISPLAY]", "[SOUND]", "[NETWORKING]"};
    static char text[(1 << 17) + 16];   /* Always ends with zeros. */
    WCHAR path[MAX_PATH + 80];
    DWORD size = 0, written;
    BOOL take = FALSE;
    if (!ExpandEnvironmentStringsW(L"%USERPROFILE%\\Documents\\My Games\\Path of Exile\\production_Config.ini", path, MAX_PATH + 80)) return;
    HANDLE in = CreateFileW(path, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, 0, NULL);
    if (in == INVALID_HANDLE_VALUE) return;
    ReadFile(in, text, 1 << 17, &size, NULL);
    CloseHandle(in);
    HANDLE out = CreateFileW(L"game.settings", GENERIC_WRITE, FILE_SHARE_READ, NULL, CREATE_ALWAYS, 0, NULL);
    if (out == INVALID_HANDLE_VALUE) return;
    for (char *line = text, *next; line < text + size; line = next) {
        for (next = line; next < text + size && *next++ != '\n';) {}
        if (!memcmp(line, "\xef\xbb\xbf", 3)) line += 3;   /* The mark at the start of the file */
        if (*line == '[') {
            take = FALSE;
            for (int i = 0; i < 3; i++) take |= !memcmp(line, wanted[i], strlen(wanted[i]));
        }
        if (take) WriteFile(out, line, (DWORD)(next - line), &written, NULL);
    }
    CloseHandle(out);
}

static BOOL CALLBACK close_window(HWND window, LPARAM id)
{
    DWORD owner = 0;
    GetWindowThreadProcessId(window, &owner);
    if (owner == (DWORD)id && IsWindowVisible(window)) PostMessageW(window, WM_CLOSE, 0, 0);
    return TRUE;
}

/*
 * The short test without the game. A driver can crash in it, or never come back, so a second process does the work and this
 * one sees to the end. It adds to the result what the other one cannot say itself.
 */
static void supervise(int limit)
{
    WCHAR program[MAX_PATH], line[MAX_PATH + 8];
    STARTUPINFOW start = {.cb = sizeof start};
    PROCESS_INFORMATION child;
    const char *trouble = NULL;
    DWORD code = 0, debugger, written;
    GetModuleFileNameW(NULL, program, MAX_PATH);
    wsprintfW(line, L"\"%s\" draw", program);
    if (!CreateProcessW(program, line, NULL, NULL, FALSE, 0, NULL, NULL, &start, &child)) return;
    for (int look = 0; !trouble && WaitForSingleObject(child.hProcess, LOOK) == WAIT_TIMEOUT; look++)
        if (find(DEBUGGER, child.dwProcessId)) trouble = "end=crash\r\n";
        else if (look >= limit) trouble = "end=silence\r\n";
    if ((debugger = find(DEBUGGER, child.dwProcessId))) end(debugger);
    if (trouble) end(child.dwProcessId);
    /* Without a debugger it is gone at once. */
    else if (GetExitCodeProcess(child.hProcess, &code) && code) trouble = "end=crash\r\n";
    if (!trouble) return;
    HANDLE out = CreateFileW(L"check.txt", FILE_APPEND_DATA, FILE_SHARE_READ, NULL, OPEN_ALWAYS, 0, NULL);
    if (out == INVALID_HANDLE_VALUE) return;
    WriteFile(out, trouble, lstrlenA(trouble), &written, NULL);
    CloseHandle(out);
}

int WINAPI WinMain(HINSTANCE self, HINSTANCE none, LPSTR arguments, int show)
{
    ULONGLONG since = 0;
    DWORD id = 0;
    HANDLE game;
    (void)none, (void)show;
    if (!lstrcmpA(arguments, "draw")) {
        check(self);
        return 0;
    }
    if (!strncmp(arguments, "speed ", 6)) return speed(arguments + 6);
    if (*arguments) {   /* "check", and perhaps for how many seconds at most */
        const char *limit = arguments;
        while (*limit && *limit != ' ') limit++;
        supervise(*limit ? atoi(limit) : 90);
        leave();
        return 0;
    }
    hold();
    tell("wait", NULL, 0, "");
    /* The game starts right before this. Winlator stays open as long as any program runs, so do not wait for long. */
    if (!(game = await(&id, 30))) {
        tell("none", NULL, 0, "");
        leave();
        return 1;
    }
    since = GetTickCount64();
    tell("run", game, since, "");
    for (int look = 1, closing = 0, crashed = 0;; look++) {
        DWORD wait = WaitForSingleObject(game, LOOK), code = 0;
        if (wait == WAIT_OBJECT_0) {
            char more[16];
            DWORD other = 0;
            ULONGLONG ended = GetTickCount64();
            HANDLE next = closing ? NULL : await(&other, 3);
            if (next) {   /* It has only started itself anew. */
                CloseHandle(game);
                game = next, id = other;
                continue;
            }
            since += GetTickCount64() - ended;
            GetExitCodeProcess(game, &code);
            wsprintfA(more, " %08x", code);
            tell("end", game, since, more);
            /* The debugger shows a crash and waits for the player. The app tells him. */
            if ((id = find(DEBUGGER, id))) end(id);
            DeleteFileW(L"game.close");
            settings();
            leave();
            return 0;
        }
        if (wait == WAIT_FAILED) return 2;
        if (look % TELL == 0) {
            count(id);
            /* A program that crashes under Wine starts the debugger itself. */
            crashed = find(DEBUGGER, id) != 0;
            tell(crashed ? "crash" : "run", game, since, crashed ? "" : busiest);
        }
        if (!closing && GetFileAttributesW(L"game.close") == INVALID_FILE_ATTRIBUTES) continue;
        /* First the way the player would do it, and only then by force. */
        if (closing++ == 0) EnumWindows(close_window, (LPARAM)id);
        else if (crashed || closing > 15) TerminateProcess(game, 1);
    }
}
