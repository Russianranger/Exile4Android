/*
 * What Winlator offers the game on this device, found out without the game: "watch.exe check" shows a moving picture for
 * twelve seconds, plays a tone and listens to the controller. check.txt tells the app what came of it, one name=value in
 * each line. It is written after every step, so the step of a crash is known too.
 *
 *   stage    the step that has begun last: start, vulkan, graphics, picture, done
 *   cores    how many of them it may use
 *   net      0 if the app has answered over the device's own network, or Windows' error code, or "silence". Missing if
 *            the app did not leave a port in check.port
 *   data     0 if the game's archive can be opened as a whole, or Windows' error code. Missing without such an archive
 *   vulkan   the graphics chip and the version of its driver interface, or why there is none
 *   layer    native or translated: the kind of the DirectX library
 *   device   0 or Windows' error code, hexadecimal
 *   chip     its name through DirectX
 *   picture  right, or the color that came out in place of the expected one
 *   frames, ms, slowest   how many pictures in how much time, and the longest wait for one
 *   sound    1 if a tone was played to its end
 *   pad      1 if there is a controller, which Winlator can also only pretend
 *   used     1 if one of its buttons or its left stick was used
 *   touch    1 if a key or the screen was used
 *   end      from watch.c, if this did not come to its end: crash, or silence
 */
#define WIN32_LEAN_AND_MEAN
#define COBJMACROS
#define __USE_MINGW_ANSI_STDIO 0   /* The one of Windows itself is enough. */
#include <winsock2.h>
#include <ws2tcpip.h>
#include <windows.h>
#include <d3d11.h>
#include <mmsystem.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <xinput.h>
#include "check.h"
#include "shaders.h"

#define SECONDS 12

static const GUID DXGI_DEVICE = {0x54ec77fa, 0x1377, 0x44e6, {0x8c, 0x32, 0x88, 0xfd, 0x5f, 0x44, 0xc8, 0x4c}};
static const GUID TEXTURE = {0x6f15aaf2, 0xd208, 0x4e89, {0x9a, 0xb4, 0x48, 0x95, 0x35, 0xd3, 0x4f, 0x9c}};

static struct { char name[12], value[200]; } facts[20];
static int touched, pressed;

/* Notes one fact, in place of an older one of the same name, and writes all of them. */
static void fact(const char *name, const char *format, ...)
{
    char text[sizeof facts + 200];
    int i = 0, length = 0;
    DWORD written;
    va_list values;
    while (i < 19 && facts[i].name[0] && strcmp(facts[i].name, name)) i++;
    lstrcpynA(facts[i].name, name, sizeof facts[i].name);
    va_start(values, format);
    _vsnprintf(facts[i].value, sizeof facts[i].value - 1, format, values);
    va_end(values);
    for (i = 0; i < 20 && facts[i].name[0]; i++) length += sprintf(text + length, "%s=%s\r\n", facts[i].name, facts[i].value);
    HANDLE out = CreateFileW(L"check.txt.new", GENERIC_WRITE, FILE_SHARE_READ, NULL, CREATE_ALWAYS, 0, NULL);
    if (out == INVALID_HANDLE_VALUE) return;
    WriteFile(out, text, length, &written, NULL);
    CloseHandle(out);
    MoveFileExW(L"check.txt.new", L"check.txt", MOVEFILE_REPLACE_EXISTING);
}

/* The game talks to the servers over the device's own network. This does the same with the app: it looks up the address,
   connects without waiting, sends a word and expects the same one back. */
static int talk(const char *port)
{
    struct addrinfo wanted = {.ai_family = AF_UNSPEC, .ai_socktype = SOCK_STREAM}, *found;
    struct timeval patience = {5, 0};
    char word[4] = "E4A", answer[4] = "";
    u_long yes = 1;
    int error = getaddrinfo("127.0.0.1", port, &wanted, &found), size = sizeof error;
    if (error) return error;
    SOCKET line = socket(found->ai_family, found->ai_socktype, found->ai_protocol);
    if (line == INVALID_SOCKET) return WSAGetLastError();
    fd_set ready = {1, {line}}, failed = {1, {line}};
    ioctlsocket(line, FIONBIO, &yes);
    if (connect(line, found->ai_addr, (int)found->ai_addrlen) && WSAGetLastError() != WSAEWOULDBLOCK) return WSAGetLastError();
    if (!select(0, NULL, &ready, &failed, &patience)) return -1;
    if (getsockopt(line, SOL_SOCKET, SO_ERROR, (char *)&error, &size)) return WSAGetLastError();
    if (error) return error;
    if (send(line, word, sizeof word, 0) != sizeof word) return WSAGetLastError();
    ready = (fd_set){1, {line}};
    if (!select(0, &ready, NULL, NULL, &patience)) return -1;
    if (recv(line, answer, sizeof answer, 0) < 0) return WSAGetLastError();
    closesocket(line);
    return memcmp(word, answer, sizeof word) ? -1 : 0;
}

static void network(void)
{
    char port[8] = "";
    DWORD size = 0;
    WSADATA about;
    HANDLE in = CreateFileW(L"check.port", GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, 0, NULL);
    if (in == INVALID_HANDLE_VALUE) return;
    ReadFile(in, port, sizeof port - 1, &size, NULL);
    CloseHandle(in);
    int error = WSAStartup(MAKEWORD(2, 2), &about);
    if (!error) error = talk(port);
    if (error == -1) fact("net", "silence");
    else fact("net", "%d", error);
}

/* The game opens its whole archive at once. That has up to 70 GB, and Android gives a program an address space of 512. */
static void archive(void)
{
    HANDLE file = CreateFileW(L"..\\Content.ggpk", GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, 0, NULL);
    if (file == INVALID_HANDLE_VALUE) return;
    LARGE_INTEGER size = {0};
    GetFileSizeEx(file, &size);
    HANDLE all = CreateFileMappingW(file, NULL, PAGE_READONLY, 0, 0, NULL);
    const volatile BYTE *view = all ? MapViewOfFile(all, FILE_MAP_READ, 0, 0, 0) : NULL;
    DWORD error = view ? 0 : GetLastError();
    if (view) {   /* A letter from its beginning, and its last byte. Nothing else gets read. */
        (void)view[size.QuadPart - 1];
        if (view[4] != 'G') error = ERROR_BAD_FORMAT;
    }
    fact("data", "%lu", error);
    if (view) UnmapViewOfFile((const void *)view);
    if (all) CloseHandle(all);
    CloseHandle(file);
}

/* The game's other renderer uses this interface directly. There are no headers for it here, so these are its fixed layouts. */
static void vulkan(void)
{
    typedef void *(WINAPI *find)(void *, const char *);
    struct { int type; const void *next; unsigned flags; const void *app; unsigned layers; const void *names; unsigned extensions; const void *more; } how = {.type = 1};
    HMODULE library = LoadLibraryW(L"vulkan-1.dll");
    find get = library ? (find)(void *)GetProcAddress(library, "vkGetInstanceProcAddr") : NULL;
    int (WINAPI *create)(const void *, const void *, void **) = get ? get(NULL, "vkCreateInstance") : NULL;
    void *instance = NULL, *chips[4] = {0};
    unsigned count = 4, facts_of[256] = {0};
    if (!create) { fact("vulkan", "no library"); return; }
    int error = create(&how, NULL, &instance);
    if (error) { fact("vulkan", "error %d", error); return; }
    int (WINAPI *list)(void *, unsigned *, void **) = get(instance, "vkEnumeratePhysicalDevices");
    void (WINAPI *describe)(void *, void *) = get(instance, "vkGetPhysicalDeviceProperties");
    error = list(instance, &count, chips);
    if (error < 0 || !count) { fact("vulkan", "no chip, error %d", error); return; }
    describe(chips[0], facts_of);
    fact("vulkan", "%.120s, Vulkan %u.%u.%u", (const char *)(facts_of + 5), facts_of[0] >> 22 & 127, facts_of[0] >> 12 & 1023, facts_of[0] & 4095);
}

/* A library for ARM64EC has a table of its native parts. All others have to be translated on this processor. */
static const char *kind(HMODULE library)
{
    const BYTE *base = (const BYTE *)library;
    const IMAGE_NT_HEADERS64 *head = (const void *)(base + ((const IMAGE_DOS_HEADER *)base)->e_lfanew);
    IMAGE_DATA_DIRECTORY place = head->OptionalHeader.DataDirectory[IMAGE_DIRECTORY_ENTRY_LOAD_CONFIG];
    if (head->FileHeader.Machine == 0xaa64) return "native";
    if (!place.VirtualAddress || *(const DWORD *)(base + place.VirtualAddress) < 0xd0) return "translated";
    return *(const ULONGLONG *)(base + place.VirtualAddress + 0xc8) ? "native" : "translated";
}

/* A short, soft tone. The system marks it as done when it was played to its end. */
static WAVEHDR sound;
static void tone(void)
{
    enum { RATE = 22050, COUNT = RATE * 6 / 10 };
    static short samples[COUNT];
    const WAVEFORMATEX format = {WAVE_FORMAT_PCM, 1, RATE, RATE * 2, 2, 16, 0};
    HWAVEOUT out;
    double before = -0.13951, now = 0, next;   /* 490 Hz: every value follows from the two before it. */
    for (int i = 0; i < COUNT; i++, before = now, now = next) {
        next = 1.98050 * now - before;
        samples[i] = (short)(now * 9000 * (COUNT - i) / COUNT * (i < 400 ? i / 400.0 : 1));
    }
    HMODULE library = LoadLibraryW(L"winmm.dll");
    MMRESULT (WINAPI *open)(HWAVEOUT *, UINT, const WAVEFORMATEX *, DWORD_PTR, DWORD_PTR, DWORD) = library ? (void *)GetProcAddress(library, "waveOutOpen") : NULL;
    MMRESULT (WINAPI *prepare)(HWAVEOUT, WAVEHDR *, UINT) = library ? (void *)GetProcAddress(library, "waveOutPrepareHeader") : NULL;
    MMRESULT (WINAPI *play)(HWAVEOUT, WAVEHDR *, UINT) = library ? (void *)GetProcAddress(library, "waveOutWrite") : NULL;
    sound.lpData = (char *)samples;
    sound.dwBufferLength = sizeof samples;
    if (open && prepare && play && !open(&out, WAVE_MAPPER, &format, 0, 0, CALLBACK_NULL) && !prepare(out, &sound, sizeof sound)) play(out, &sound, sizeof sound);
}

static DWORD (WINAPI *pad_state)(DWORD, XINPUT_STATE *);

/* Looks for a controller, and for what is done with it. Returns where its stick wants the bar, or -1. */
static float pads(void)
{
    static const WCHAR *const names[] = {L"xinput1_4.dll", L"xinput1_3.dll", L"xinput9_1_0.dll"};
    static int seen, used;
    XINPUT_STATE state;
    float place = -1;
    for (int i = 0; i < 3 && !pad_state; i++) {
        HMODULE library = LoadLibraryW(names[i]);
        if (library) pad_state = (void *)GetProcAddress(library, "XInputGetState");
    }
    pressed = 0;
    for (DWORD i = 0; i < 4 && pad_state; i++) {
        if (pad_state(i, &state) != ERROR_SUCCESS) continue;
        if (!seen++) fact("pad", "1");
        if (state.Gamepad.wButtons) pressed = 1;
        if (abs(state.Gamepad.sThumbLX) > 8000) place = 0.5f + state.Gamepad.sThumbLX / 70000.0f;
    }
    if ((pressed || place >= 0) && !used++) fact("used", "1");
    return place;
}

static LRESULT CALLBACK heard(HWND window, UINT message, WPARAM a, LPARAM b)
{
    if ((message == WM_LBUTTONDOWN || message == WM_KEYDOWN) && !touched++) fact("touch", "1");
    if (message == WM_CLOSE) PostQuitMessage(0);
    return message == WM_CLOSE ? 0 : DefWindowProcW(window, message, a, b);
}

/* One dot of the picture has to have this color, give or take a little. */
static int right(const BYTE *dot, float red, float green, float blue)
{
    return abs(dot[0] - (int)(red * 255)) < 8 && abs(dot[1] - (int)(green * 255)) < 8 && abs(dot[2] - (int)(blue * 255)) < 8;
}

static void picture(HWND window)
{
    typedef HRESULT (WINAPI *start)(void *, D3D_DRIVER_TYPE, HMODULE, UINT, const D3D_FEATURE_LEVEL *, UINT, UINT, const DXGI_SWAP_CHAIN_DESC *,
                                    IDXGISwapChain **, ID3D11Device **, D3D_FEATURE_LEVEL *, ID3D11DeviceContext **);
    const D3D_FEATURE_LEVEL level = D3D_FEATURE_LEVEL_11_0;
    DXGI_SWAP_CHAIN_DESC screen = {.BufferUsage = DXGI_USAGE_RENDER_TARGET_OUTPUT, .BufferCount = 2, .OutputWindow = window, .Windowed = TRUE, .SampleDesc = {1, 0}};
    IDXGISwapChain *chain = NULL;
    ID3D11Device *device = NULL;
    ID3D11DeviceContext *context = NULL;
    ID3D11Texture2D *back = NULL, *copy = NULL;
    ID3D11RenderTargetView *target = NULL;
    ID3D11VertexShader *vs = NULL;
    ID3D11PixelShader *ps = NULL;
    ID3D11Buffer *numbers = NULL;
    HMODULE library = LoadLibraryW(L"d3d11.dll");
    start make = library ? (start)(void *)GetProcAddress(library, "D3D11CreateDeviceAndSwapChain") : NULL;
    RECT area;
    HRESULT hr;
    if (!make) { fact("device", "no library"); return; }
    fact("layer", "%s", kind(library));
    GetClientRect(window, &area);
    screen.BufferDesc.Width = area.right;
    screen.BufferDesc.Height = area.bottom;
    screen.BufferDesc.Format = DXGI_FORMAT_R8G8B8A8_UNORM;
    hr = make(NULL, D3D_DRIVER_TYPE_HARDWARE, NULL, 0, &level, 1, D3D11_SDK_VERSION, &screen, &chain, &device, NULL, &context);
    fact("device", "%lx", (unsigned long)hr);
    if (FAILED(hr)) return;

    IDXGIDevice *dxgi = NULL;
    IDXGIAdapter *adapter = NULL;
    DXGI_ADAPTER_DESC chip;
    if (SUCCEEDED(ID3D11Device_QueryInterface(device, &DXGI_DEVICE, (void **)&dxgi)) && SUCCEEDED(IDXGIDevice_GetAdapter(dxgi, &adapter)) &&
        SUCCEEDED(IDXGIAdapter_GetDesc(adapter, &chip))) {
        char name[128 * 3] = "";
        WideCharToMultiByte(CP_UTF8, 0, chip.Description, -1, name, sizeof name, NULL, NULL);
        fact("chip", "%.150s", name);
    }

    D3D11_TEXTURE2D_DESC dots = {2, 1, 1, 1, DXGI_FORMAT_R8G8B8A8_UNORM, {1, 0}, D3D11_USAGE_STAGING, 0, D3D11_CPU_ACCESS_READ, 0};
    D3D11_BUFFER_DESC room = {16, D3D11_USAGE_DEFAULT, D3D11_BIND_CONSTANT_BUFFER, 0, 0, 0};
    D3D11_VIEWPORT view = {0, 0, area.right, area.bottom, 0, 1};
    if (FAILED(hr = IDXGISwapChain_GetBuffer(chain, 0, &TEXTURE, (void **)&back)) ||
        FAILED(hr = ID3D11Device_CreateRenderTargetView(device, (ID3D11Resource *)back, NULL, &target)) ||
        FAILED(hr = ID3D11Device_CreateVertexShader(device, vs_code, sizeof vs_code, NULL, &vs)) ||
        FAILED(hr = ID3D11Device_CreatePixelShader(device, ps_code, sizeof ps_code, NULL, &ps)) ||
        FAILED(hr = ID3D11Device_CreateBuffer(device, &room, NULL, &numbers)) ||
        FAILED(hr = ID3D11Device_CreateTexture2D(device, &dots, NULL, &copy))) {
        fact("picture", "error %lx", (unsigned long)hr);
        return;
    }
    fact("stage", "picture");
    ULONGLONG began = GetTickCount64(), last = began, looked = 0;
    DWORD frames = 0, slowest = 0;
    for (MSG message;;) {
        while (PeekMessageW(&message, NULL, 0, 0, PM_REMOVE)) {
            if (message.message == WM_QUIT) goto over;
            DispatchMessageW(&message);
        }
        float stick = pads();
        float now[4] = {stick >= 0 ? stick : 0.1f + (GetTickCount64() - began) % 4000 / 5000.0f, pressed, area.right, area.bottom};
        ID3D11DeviceContext_UpdateSubresource(context, (ID3D11Resource *)numbers, 0, NULL, now, 0, 0);
        ID3D11DeviceContext_OMSetRenderTargets(context, 1, &target, NULL);
        ID3D11DeviceContext_RSSetViewports(context, 1, &view);
        ID3D11DeviceContext_IASetPrimitiveTopology(context, D3D11_PRIMITIVE_TOPOLOGY_TRIANGLELIST);
        ID3D11DeviceContext_VSSetShader(context, vs, NULL, 0);
        ID3D11DeviceContext_PSSetShader(context, ps, NULL, 0);
        ID3D11DeviceContext_PSSetConstantBuffers(context, 0, 1, &numbers);
        ID3D11DeviceContext_Draw(context, 3, 0);
        /* Looks at the picture itself once a second: a dot in the bar, and one beside it. */
        if (GetTickCount64() - looked >= 1000) {
            int at[2] = {(int)(now[0] * area.right), (int)((now[0] < 0.5f ? now[0] + 0.3f : now[0] - 0.3f) * area.right)}, half = area.bottom / 2;
            D3D11_MAPPED_SUBRESOURCE seen;
            for (int i = 0; i < 2; i++) {
                D3D11_BOX one = {at[i], half, 0, at[i] + 1, half + 1, 1};
                ID3D11DeviceContext_CopySubresourceRegion(context, (ID3D11Resource *)copy, 0, i, 0, 0, (ID3D11Resource *)back, 0, &one);
            }
            if (SUCCEEDED(ID3D11DeviceContext_Map(context, (ID3D11Resource *)copy, 0, D3D11_MAP_READ, 0, &seen))) {
                const BYTE *dot = seen.pData;
                float light = 0.1f * (1 - (half + 0.5f) / area.bottom);
                if ((pressed ? right(dot, 0.5f, 0.85f, 0.76f) : right(dot, 0.94f, 0.76f, 0.49f)) && right(dot + 4, 0.05f + light, 0.08f + light, 0.13f + light))
                    fact("picture", "right");
                else fact("picture", "%02x%02x%02x %02x%02x%02x", dot[0], dot[1], dot[2], dot[4], dot[5], dot[6]);
                ID3D11DeviceContext_Unmap(context, (ID3D11Resource *)copy, 0);
            }
            looked = GetTickCount64();
        }
        hr = IDXGISwapChain_Present(chain, 1, 0);
        ULONGLONG time = GetTickCount64();
        if (FAILED(hr)) { fact("picture", "error %lx", (unsigned long)hr); break; }
        /* The first second goes to everything that is only made once. */
        if (time - began >= 1000) {
            if (frames++ && time - last > slowest) slowest = (DWORD)(time - last);
        }
        last = time;
        if (time - began >= SECONDS * 1000) break;
    }
over:
    fact("frames", "%lu", frames);
    fact("ms", "%lu", last - began > 1000 ? (DWORD)(last - began - 1000) : 0);
    fact("slowest", "%lu", slowest);
    ID3D11DeviceContext_ClearState(context);
    ID3D11DeviceContext_Flush(context);
}

void check(HINSTANCE self)
{
    DWORD_PTR mine = 0, all = 0;
    int cores = 0;
    fact("stage", "start");
    GetProcessAffinityMask(GetCurrentProcess(), &mine, &all);
    for (; mine; mine >>= 1) cores += mine & 1;
    fact("cores", "%d", cores);
    WNDCLASSW kind_of = {.lpfnWndProc = heard, .hInstance = self, .lpszClassName = L"Exile4AndroidCheck", .hCursor = LoadCursorW(NULL, (LPCWSTR)IDC_ARROW)};
    RegisterClassW(&kind_of);
    HWND window = CreateWindowW(kind_of.lpszClassName, L"Exile4Android", WS_POPUP | WS_VISIBLE, 0, 0, GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN), NULL, NULL, self, NULL);
    SetForegroundWindow(window);
    tone();
    network();
    archive();
    fact("stage", "vulkan");
    vulkan();
    fact("stage", "graphics");
    picture(window);
    for (int i = 0; i < 20 && !(sound.dwFlags & WHDR_DONE); i++) Sleep(100);
    fact("sound", "%d", sound.dwFlags & WHDR_DONE ? 1 : 0);
    fact("stage", "done");
    DestroyWindow(window);
}
