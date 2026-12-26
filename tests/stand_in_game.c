/*
 * Stands in for the game's Windows program where the real one cannot run: a window that counts, notes how it was started,
 * and ends the way how.txt beside it says:
 *
 *   for <seconds>      closes by itself
 *   crash <seconds>    ends as if it had read from nowhere
 *   again <seconds>    starts itself anew, once, and closes
 *   deaf               does not listen when it is asked to close
 *   (nothing)          runs until it is asked to close
 */
#define WIN32_LEAN_AND_MEAN
#include <winsock2.h>
#include <ws2tcpip.h>
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <tlhelp32.h>

static int ticks, keys, deaf;
static char reached[200];

static LRESULT CALLBACK proc(HWND window, UINT message, WPARAM a, LPARAM b)
{
    PAINTSTRUCT paint;
    char text[160];
    switch (message) {
    case WM_TIMER: ticks++; InvalidateRect(window, NULL, FALSE); return 0;
    case WM_KEYDOWN: keys++; return 0;
    case WM_PAINT:
        BeginPaint(window, &paint);
        SetBkColor(paint.hdc, RGB(20, 40, 70));
        SetTextColor(paint.hdc, RGB(255, 220, 120));
        wsprintfA(text, "Stand-in for the game   %d   keys %d        ", ticks / 10, keys);
        TextOutA(paint.hdc, 80, 80, text, lstrlenA(text));
        EndPaint(window, &paint);
        return 0;
    case WM_CLOSE: if (deaf) return 0; break;
    case WM_DESTROY: PostQuitMessage(0); return 0;
    }
    return DefWindowProcW(window, message, a, b);
}

/* Asks for a DirectX 11 device as the game does. The graphics layer then writes its log, whether it finds a chip or not. */
static HRESULT device(void)
{
    typedef HRESULT (WINAPI *create)(void *, int, HMODULE, UINT, const int *, UINT, UINT, void **, int *, void **);
    HMODULE layer = LoadLibraryW(L"d3d11.dll");
    create make = layer ? (create)(void *)GetProcAddress(layer, "D3D11CreateDevice") : NULL;
    void *made = NULL;
    return make ? make(NULL, 1, NULL, 0, NULL, 0, 7, &made, NULL, NULL) : E_NOTIMPL;
}

/* Asks each of the servers for a connection, with the calls that the game uses. The patch server also gets the game's first
   words, and has to answer them. Zero is a success, everything else an error code of Windows. */
static void reach(void)
{
    static const char *const ports[] = {"12995", "18080", "20493", "6112"};
    struct addrinfo wanted = {.ai_family = AF_UNSPEC, .ai_socktype = SOCK_STREAM}, *found;
    WSADATA about;
    WSAStartup(MAKEWORD(2, 2), &about);
    for (int i = 0; i < 4; i++) {
        struct timeval patience = {5, 0};
        char answer[64];
        u_long yes = 1;
        int error = getaddrinfo("127.0.0.1", ports[i], &wanted, &found), size = sizeof error;
        if (!error) {
            SOCKET line = socket(found->ai_family, found->ai_socktype, found->ai_protocol);
            fd_set ready = {1, {line}}, failed = {1, {line}};
            ioctlsocket(line, FIONBIO, &yes);
            connect(line, found->ai_addr, (int)found->ai_addrlen);
            if (!select(0, NULL, &ready, &failed, &patience)) error = WSAETIMEDOUT;
            else getsockopt(line, SOL_SOCKET, SO_ERROR, (char *)&error, &size);
            ready = (fd_set){1, {line}};
            if (!error && !i && (send(line, "\1\7", 2, 0) != 2 || !select(0, &ready, NULL, NULL, &patience) || recv(line, answer, sizeof answer, 0) < 33 || answer[0] != 2))
                error = -1;
            closesocket(line);
        }
        sprintf(reached + strlen(reached), "%s:%d ", ports[i], error);
    }
}

/* How it was started, and what it would find. */
static void note(HWND window, HRESULT graphics)
{
    DWORD_PTR mine = 0, all = 0;
    WCHAR folder[600], path[700], line[400];
    GetCurrentDirectoryW(600, folder);
    GetProcessAffinityMask(GetCurrentProcess(), &mine, &all);
    FILE *out = _wfopen(L"started.new", L"w, ccs=UTF-8"), *in;
    if (!out) return;
    fwprintf(out, L"command=%ls\nfolder=%ls\nfront=%d\nkeys=%d\ncores=%llx\n", GetCommandLineW(), folder, GetForegroundWindow() == window, keys, (unsigned long long)mine);
    fwprintf(out, L"dxvk log=%hs\ngraphics=%08lx\nservers=%hs\n", getenv("DXVK_LOG_PATH") ? getenv("DXVK_LOG_PATH") : "none", (unsigned long)graphics, reached);
    ExpandEnvironmentStringsW(L"%USERPROFILE%\\Documents\\My Games\\Path of Exile\\production_Config.ini", path, 700);
    in = _wfopen(path, L"r, ccs=UTF-8");
    fwprintf(out, L"settings=%ls\n", in ? L"yes" : L"no");
    while (in && fgetws(line, 400, in)) if (!wcsncmp(line, L"device_type=", 12)) fputws(line, out);
    if (in) fclose(in);
    PROCESSENTRY32W e = {.dwSize = sizeof e};
    HANDLE programs = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    fputws(L"programs=", out);
    for (BOOL more = Process32FirstW(programs, &e); more; more = Process32NextW(programs, &e)) fwprintf(out, L"%ls ", e.szExeFile);
    fputws(L"\n", out);
    fclose(out);
    MoveFileExW(L"started.new", L"started.txt", MOVEFILE_REPLACE_EXISTING);
}

int WINAPI wWinMain(HINSTANCE self, HINSTANCE none, PWSTR arguments, int show)
{
    ULONGLONG begun = GetTickCount64();
    char how[40] = "";
    int limit = 0;
    WNDCLASSW kind = {.lpfnWndProc = proc, .hInstance = self, .lpszClassName = L"POEWindowClass"};
    MSG message;
    (void)none, (void)show;
    FILE *in = _wfopen(L"how.txt", L"r");
    if (in) {
        if (fscanf(in, "%39s %d", how, &limit) < 1) how[0] = 0;
        fclose(in);
    }
    deaf = !strcmp(how, "deaf");
    kind.hbrBackground = CreateSolidBrush(RGB(20, 40, 70));
    RegisterClassW(&kind);
    HWND window = CreateWindowW(L"POEWindowClass", L"Path of Exile", WS_POPUP | WS_VISIBLE, 0, 0, 1280, 720, NULL, NULL, self, NULL);
    HRESULT graphics = device();
    reach();
    SetTimer(window, 1, 100, NULL);
    while (GetMessageW(&message, NULL, 0, 0) > 0) {
        TranslateMessage(&message);
        DispatchMessageW(&message);
        if (message.message != WM_TIMER) continue;
        if (ticks % 20 == 10) note(window, graphics);
        if (!limit || GetTickCount64() - begun < limit * 1000ull) continue;
        if (!strcmp(how, "crash")) RaiseException(EXCEPTION_ACCESS_VIOLATION, 0, 0, NULL);
        if (!strcmp(how, "again")) {
            STARTUPINFOW start = {.cb = sizeof start};
            PROCESS_INFORMATION next;
            WCHAR program[MAX_PATH], line[MAX_PATH + 8];
            FILE *out = _wfopen(L"how.txt", L"w");   /* The next one runs until it is closed. */
            if (out) fclose(out);
            GetModuleFileNameW(NULL, program, MAX_PATH);
            swprintf(line, MAX_PATH + 8, L"\"%ls\" 2", program);
            CreateProcessW(program, line, NULL, NULL, FALSE, 0, NULL, NULL, &start, &next);
        }
        (void)arguments;
        return 0;
    }
    return 0;
}
