/*
 * Runs beside the game inside Winlator, without a window. It tells the app that the game runs and how it ended, what it
 * costs, and closes it when the app asks. The app cannot see into Winlator, but both see the game folder.
 *
 * It starts nothing and holds nothing: if this program fails, the game goes on without it.
 *
 *   game.status   one line, replaced every ten seconds:
 *                 wait                        looking for the game
 *                 run <s> <cpu ms> <MB>       it runs
 *                 crash <s> <cpu ms> <MB>     it has crashed, and Wine still shows that
 *                 end <s> <cpu ms> <MB> <exit code, hexadecimal>
 *   game.close    from the app: close the game
 */
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <psapi.h>
#include <tlhelp32.h>

static const WCHAR GAME[] = L"Game.patched.exe", DEBUGGER[] = L"winedbg.exe";
#define LOOK 1000   /* milliseconds between two looks */
#define TELL 10     /* looks between two status lines */

/* The processor time of the game, in units of 100 ns. Wine only tells it for each thread, and forgets those that ended. */
static struct { DWORD id; ULONGLONG used; } threads[1024];
static ULONGLONG used;

static ULONGLONG whole(FILETIME t) { return (ULONGLONG)t.dwHighDateTime << 32 | t.dwLowDateTime; }

static void count(DWORD process)
{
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
            threads[i].id = e.th32ThreadID;
            threads[i].used = now;
        }
        CloseHandle(thread);
    }
    CloseHandle(all);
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

static BOOL CALLBACK close_window(HWND window, LPARAM id)
{
    DWORD owner = 0;
    GetWindowThreadProcessId(window, &owner);
    if (owner == (DWORD)id && IsWindowVisible(window)) PostMessageW(window, WM_CLOSE, 0, 0);
    return TRUE;
}

int WINAPI WinMain(HINSTANCE self, HINSTANCE none, LPSTR arguments, int show)
{
    ULONGLONG since = 0;
    DWORD id = 0;
    HANDLE game = NULL;
    (void)self, (void)none, (void)arguments, (void)show;
    /* A wish from an earlier game does not count. */
    DeleteFileW(L"game.close");
    tell("wait", NULL, 0, "");
    /* The game starts right before this. Winlator stays open as long as any program runs, so do not wait for long. */
    for (int look = 0; look < 30 && !game; look++) {
        if (look) Sleep(LOOK);
        if ((id = find(GAME, 0))) game = OpenProcess(SYNCHRONIZE | PROCESS_QUERY_INFORMATION | PROCESS_VM_READ | PROCESS_TERMINATE, FALSE, id);
    }
    if (!game) return 1;
    since = GetTickCount64();
    tell("run", game, since, "");
    for (int look = 1, closing = 0;; look++) {
        DWORD wait = WaitForSingleObject(game, LOOK), code = 0;
        if (wait == WAIT_OBJECT_0) {
            char more[16];
            GetExitCodeProcess(game, &code);
            wsprintfA(more, " %08x", code);
            tell("end", game, since, more);
            DeleteFileW(L"game.close");
            return 0;
        }
        if (wait == WAIT_FAILED) return 2;
        if (look % TELL == 0) {
            count(id);
            /* A program that crashes under Wine starts the debugger itself. */
            tell(find(DEBUGGER, id) ? "crash" : "run", game, since, "");
        }
        if (!closing && GetFileAttributesW(L"game.close") == INVALID_FILE_ATTRIBUTES) continue;
        /* First the way the player would do it, and only then by force. */
        if (closing++ == 0) EnumWindows(close_window, (LPARAM)id);
        else if (closing > 15) TerminateProcess(game, 1);
    }
}
