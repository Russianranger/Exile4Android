/*
 * What Winlator offers the game on this device, found out without the game: "watch.exe check" shows a moving picture for
 * twelve seconds, plays a tone and listens to the controller. Then it measures for about twenty seconds how fast the device
 * is at the kind of work that the game has for it. Whatever else the device is doing can only slow that down, so everything
 * is measured three times, and the best counts. check.txt tells the app what came of it, one name=value in each line. It is
 * written after every step, so the step of a crash is known too.
 *
 *   stage    the step that has begun last: start, vulkan, graphics, picture, speed, done
 *   cores    how many cores of the processor it may use
 *   net      0 if the app has answered over the device's own network, or Windows' error code, or "silence", or "no port" if
 *            the app has not left one in check.port
 *   data     0 if the game's archive can be opened as a whole, or Windows' error code, or "none" without such an archive
 *   disk     how many MB of it come in a second, in pieces from all over it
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
 *   ordered  1 if the translator keeps the order in which a PC writes to its memory, 0 if not, and missing without it
 *   one      what one thread of the processor does with the cores and the translation that the game has now, see speed.c
 *   swapped  the same with the other choice for that order
 *   cool     the same as "one" on the cores of the app's cool mode, if the game now has all. Or the other way round: "full"
 *   four     four threads at a time, or fewer if there are not so many cores
 *   flops    how many thousand million sums the graphics chip does in a second
 *   texels   how many million dots of a picture it can look at in a second
 *   calls    how many thousand things it can be told to draw in a second, one by one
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

static struct { char name[12], value[200]; } facts[32];
static int touched, pressed;

/* Notes one fact, in place of an older one of the same name, and writes all of them. */
static void fact(const char *name, const char *format, ...)
{
    static char text[sizeof facts + 200];
    int i = 0, length = 0;
    DWORD written;
    va_list values;
    while (i < 31 && facts[i].name[0] && strcmp(facts[i].name, name)) i++;
    lstrcpynA(facts[i].name, name, sizeof facts[i].name);
    va_start(values, format);
    _vsnprintf(facts[i].value, sizeof facts[i].value - 1, format, values);
    va_end(values);
    for (i = 0; i < 32 && facts[i].name[0]; i++) length += sprintf(text + length, "%s=%s\r\n", facts[i].name, facts[i].value);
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
    if (in != INVALID_HANDLE_VALUE) {
        ReadFile(in, port, sizeof port - 1, &size, NULL);
        CloseHandle(in);
    }
    if (!*port) { fact("net", "no port"); return; }
    int error = WSAStartup(MAKEWORD(2, 2), &about);
    if (!error) error = talk(port);
    if (error == -1) fact("net", "silence");
    else fact("net", "%d", error);
}

static double now(void)
{
    LARGE_INTEGER count, second;
    QueryPerformanceFrequency(&second);
    QueryPerformanceCounter(&count);
    return (double)count.QuadPart / second.QuadPart;
}

enum { TURNS = 3 };
typedef struct { int enough, turns, done; double began, best; } measure;

/* Notes that so much more is done. A turn takes 0.3 seconds, or less if enough is done before. TRUE until all turns are over. */
static BOOL counts(measure *m, int done)
{
    double took = now() - m->began;
    m->done += done;
    if (took < 0.3 && (!m->enough || m->done < m->enough)) return TRUE;
    if (m->done / took > m->best) m->best = m->done / took;
    m->began = now();
    m->done = 0;
    return ++m->turns < TURNS;
}

/* The game opens its whole archive at once. That has up to 70 GB, and Android gives a program an address space of 512. */
static void archive(void)
{
    enum { PIECE = 1 << 18, PAGE = 1 << 12 };
    HANDLE file = CreateFileW(L"..\\Content.ggpk", GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, 0, NULL);
    if (file == INVALID_HANDLE_VALUE) {
        DWORD why = GetLastError();
        if (why == ERROR_FILE_NOT_FOUND) fact("data", "none");
        else fact("data", "%lu", why);
        return;
    }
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
    /* Then it fetches from there what it needs next, a piece here and a piece there. */
    if (!error && size.QuadPart > PIECE * 64) {
        ULONGLONG place = 0;
        measure pieces = {.enough = 80, .began = now()};
        do {
            place = (place + size.QuadPart / 256 * 157 + PIECE * 5) % (size.QuadPart - PIECE);
            for (int at = 0; at < PIECE; at += PAGE) (void)view[place + at];
        } while (counts(&pieces, 1));
        fact("disk", "%u", (unsigned)(pieces.best / 4));
    }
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

/* What it takes to draw. All of it stays until the end, because the bar also shows how far the measuring has come. */
static BOOL draws;   /* The picture has come to its end. */
static IDXGISwapChain *chain;
static ID3D11Device *device;
static ID3D11DeviceContext *context;
static ID3D11Texture2D *back;
static ID3D11RenderTargetView *target;
static ID3D11VertexShader *vs;
static ID3D11PixelShader *ps;
static ID3D11Buffer *numbers;
static D3D11_VIEWPORT whole;

/* A bar at this place, from 0 at the left to 1 at the right. */
static void bar(float place)
{
    float now[4] = {place, pressed, whole.Width, whole.Height};
    ID3D11DeviceContext_UpdateSubresource(context, (ID3D11Resource *)numbers, 0, NULL, now, 0, 0);
    ID3D11DeviceContext_OMSetRenderTargets(context, 1, &target, NULL);
    ID3D11DeviceContext_RSSetViewports(context, 1, &whole);
    ID3D11DeviceContext_IASetPrimitiveTopology(context, D3D11_PRIMITIVE_TOPOLOGY_TRIANGLELIST);
    ID3D11DeviceContext_VSSetShader(context, vs, NULL, 0);
    ID3D11DeviceContext_PSSetShader(context, ps, NULL, 0);
    ID3D11DeviceContext_PSSetConstantBuffers(context, 0, 1, &numbers);
    ID3D11DeviceContext_Draw(context, 3, 0);
}

static BOOL closed;   /* Somebody has closed the window. */
static void messages(void)
{
    for (MSG message; PeekMessageW(&message, NULL, 0, 0, PM_REMOVE);) {
        if (message.message == WM_QUIT) closed = TRUE;
        DispatchMessageW(&message);
    }
}

/* Whether the graphics work. It draws for twelve seconds and looks at the picture itself. */
static BOOL picture(HWND window)
{
    typedef HRESULT (WINAPI *start)(void *, D3D_DRIVER_TYPE, HMODULE, UINT, const D3D_FEATURE_LEVEL *, UINT, UINT, const DXGI_SWAP_CHAIN_DESC *,
                                    IDXGISwapChain **, ID3D11Device **, D3D_FEATURE_LEVEL *, ID3D11DeviceContext **);
    const D3D_FEATURE_LEVEL level = D3D_FEATURE_LEVEL_11_0;
    DXGI_SWAP_CHAIN_DESC screen = {.BufferUsage = DXGI_USAGE_RENDER_TARGET_OUTPUT, .BufferCount = 2, .OutputWindow = window, .Windowed = TRUE, .SampleDesc = {1, 0}};
    ID3D11Texture2D *copy = NULL;
    HMODULE library = LoadLibraryW(L"d3d11.dll");
    start make = library ? (start)(void *)GetProcAddress(library, "D3D11CreateDeviceAndSwapChain") : NULL;
    RECT area;
    HRESULT hr;
    if (!make) { fact("device", "no library"); return FALSE; }
    fact("layer", "%s", kind(library));
    GetClientRect(window, &area);
    whole = (D3D11_VIEWPORT){0, 0, area.right, area.bottom, 0, 1};
    screen.BufferDesc.Width = area.right;
    screen.BufferDesc.Height = area.bottom;
    screen.BufferDesc.Format = DXGI_FORMAT_R8G8B8A8_UNORM;
    hr = make(NULL, D3D_DRIVER_TYPE_HARDWARE, NULL, 0, &level, 1, D3D11_SDK_VERSION, &screen, &chain, &device, NULL, &context);
    fact("device", "%lx", (unsigned long)hr);
    if (FAILED(hr)) return FALSE;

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
    if (FAILED(hr = IDXGISwapChain_GetBuffer(chain, 0, &TEXTURE, (void **)&back)) ||
        FAILED(hr = ID3D11Device_CreateRenderTargetView(device, (ID3D11Resource *)back, NULL, &target)) ||
        FAILED(hr = ID3D11Device_CreateVertexShader(device, vs_code, sizeof vs_code, NULL, &vs)) ||
        FAILED(hr = ID3D11Device_CreatePixelShader(device, ps_code, sizeof ps_code, NULL, &ps)) ||
        FAILED(hr = ID3D11Device_CreateBuffer(device, &room, NULL, &numbers)) ||
        FAILED(hr = ID3D11Device_CreateTexture2D(device, &dots, NULL, &copy))) {
        fact("picture", "error %lx", (unsigned long)hr);
        return FALSE;
    }
    fact("stage", "picture");
    ULONGLONG began = GetTickCount64(), last = began, looked = 0;
    DWORD frames = 0, slowest = 0;
    while (messages(), !closed) {
        float stick = pads(), place = stick >= 0 ? stick : 0.1f + (GetTickCount64() - began) % 4000 / 5000.0f;
        bar(place);
        /* Looks at the picture itself once a second: a dot in the bar, and one beside it. */
        if (GetTickCount64() - looked >= 1000) {
            int at[2] = {(int)(place * area.right), (int)((place < 0.5f ? place + 0.3f : place - 0.3f) * area.right)}, half = area.bottom / 2;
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
    fact("frames", "%lu", frames);
    fact("ms", "%lu", last - began > 1000 ? (DWORD)(last - began - 1000) : 0);
    fact("slowest", "%lu", slowest);
    return SUCCEEDED(hr) && !closed;
}

/* Waits until the graphics chip is through with everything that it has been told. */
static BOOL finish(ID3D11Query *mark)
{
    BOOL over = FALSE;
    ID3D11DeviceContext_End(context, (ID3D11Asynchronous *)mark);
    for (DWORD began = GetTickCount(); GetTickCount() - began < 10000; Sleep(1))
        if (ID3D11DeviceContext_GetData(context, (ID3D11Asynchronous *)mark, &over, sizeof over, 0) != S_FALSE) return over;
    return FALSE;
}

/*
 * What the graphics chip can do, without the limit for pictures on the screen: it draws into pictures that nobody sees, each
 * of them made from the one before, as large as those of the game. Then it gets many small things to draw, one by one.
 */
static void chip_speed(void)
{
    enum { WIDTH = 1280, HEIGHT = 720 };
    D3D11_TEXTURE2D_DESC canvas = {WIDTH, HEIGHT, 1, 1, DXGI_FORMAT_R8G8B8A8_UNORM, {1, 0}, D3D11_USAGE_DEFAULT, D3D11_BIND_RENDER_TARGET | D3D11_BIND_SHADER_RESOURCE, 0, 0};
    D3D11_SAMPLER_DESC smooth = {D3D11_FILTER_MIN_MAG_MIP_LINEAR, D3D11_TEXTURE_ADDRESS_WRAP, D3D11_TEXTURE_ADDRESS_WRAP, D3D11_TEXTURE_ADDRESS_WRAP, 0, 1, D3D11_COMPARISON_NEVER, {0}, 0, D3D11_FLOAT32_MAX};
    D3D11_BUFFER_DESC room = {256, D3D11_USAGE_DYNAMIC, D3D11_BIND_CONSTANT_BUFFER, D3D11_CPU_ACCESS_WRITE, 0, 0};
    D3D11_QUERY_DESC event = {D3D11_QUERY_EVENT, 0};
    const D3D11_VIEWPORT all = {0, 0, WIDTH, HEIGHT, 0, 1}, dot = {0, 0, 1, 1, 0, 1};
    /* The second one tells the size of a dot. */
    const float much[2][4] = {{0.31f, -0.27f, 0.43f, -0.19f}, {1.0f / WIDTH, 1.0f / HEIGHT, 1.0f / WIDTH, 1.0f / HEIGHT}}, dark[4] = {0.2f, 0.4f, 0.6f, 1};
    ID3D11Texture2D *canvases[2];
    ID3D11RenderTargetView *into[2];
    ID3D11ShaderResourceView *from[2], *none = NULL;
    ID3D11PixelShader *programs[2];
    ID3D11SamplerState *between;
    ID3D11Buffer *own;
    ID3D11Query *mark;
    for (int i = 0; i < 2; i++) {
        if (FAILED(ID3D11Device_CreateTexture2D(device, &canvas, NULL, &canvases[i])) ||
            FAILED(ID3D11Device_CreateRenderTargetView(device, (ID3D11Resource *)canvases[i], NULL, &into[i])) ||
            FAILED(ID3D11Device_CreateShaderResourceView(device, (ID3D11Resource *)canvases[i], NULL, &from[i])) ||
            FAILED(ID3D11Device_CreatePixelShader(device, i ? looks_code : sums_code, i ? sizeof looks_code : sizeof sums_code, NULL, &programs[i]))) return;
        ID3D11DeviceContext_ClearRenderTargetView(context, into[i], dark);
    }
    if (FAILED(ID3D11Device_CreateSamplerState(device, &smooth, &between)) || FAILED(ID3D11Device_CreateBuffer(device, &room, NULL, &own)) ||
        FAILED(ID3D11Device_CreateQuery(device, &event, &mark))) return;
    ID3D11DeviceContext_PSSetSamplers(context, 0, 1, &between);
    for (int which = 0; which < 2 && !closed; which++) {
        measure pictures = {0};
        double first = now(), took;
        int side = 0;
        messages();
        bar(0.85f + which * 0.05f);
        IDXGISwapChain_Present(chain, 0, 0);
        ID3D11DeviceContext_UpdateSubresource(context, (ID3D11Resource *)numbers, 0, NULL, much[which], 0, 0);
        ID3D11DeviceContext_PSSetShader(context, programs[which], NULL, 0);
        ID3D11DeviceContext_RSSetViewports(context, 1, &all);
        /* Some at a time, so that the waiting for them hardly counts. At first the driver is still busy with the program, and may
           leave out what it cannot draw yet. The chip also needs a moment to come up to its speed. */
        for (int some = 1;; some *= took < 0.05 && some < 64 ? 2 : 1) {
            if (!pictures.began && now() - first > 0.5) pictures.began = now();
            for (int i = 0; i < some; i++, side ^= 1) {
                ID3D11DeviceContext_PSSetShaderResources(context, 0, 1, &none);
                ID3D11DeviceContext_OMSetRenderTargets(context, 1, &into[side], NULL);
                ID3D11DeviceContext_PSSetShaderResources(context, 0, 1, &from[!side]);
                ID3D11DeviceContext_Draw(context, 3, 0);
            }
            took = now();
            if (!finish(mark)) return;
            took = now() - took;
            if (!pictures.began && took > 2) return;   /* Something draws here that is no chip. */
            if (pictures.began && !counts(&pictures, some)) break;
        }
        double dots = pictures.best * WIDTH * HEIGHT;
        if (which) fact("texels", "%u", (unsigned)(dots * 16 / 1e6));
        else fact("flops", "%u", (unsigned)(dots * 1024 / 1e9));
    }
    /* Every thing in a game has a place of its own, and some have another surface than the one before. */
    messages();
    bar(0.95f);
    IDXGISwapChain_Present(chain, 0, 0);
    ID3D11DeviceContext_PSSetShaderResources(context, 0, 1, &none);
    ID3D11DeviceContext_OMSetRenderTargets(context, 1, &into[0], NULL);
    ID3D11DeviceContext_RSSetViewports(context, 1, &dot);
    ID3D11DeviceContext_PSSetShader(context, ps, NULL, 0);
    ID3D11DeviceContext_PSSetConstantBuffers(context, 0, 1, &own);
    ID3D11DeviceContext_VSSetConstantBuffers(context, 0, 1, &own);
    measure things = {.began = now()};
    do {
        for (int i = 0; i < 2000; i++) {
            D3D11_MAPPED_SUBRESOURCE place;
            if (FAILED(ID3D11DeviceContext_Map(context, (ID3D11Resource *)own, 0, D3D11_MAP_WRITE_DISCARD, 0, &place))) return;
            for (int k = 0; k < 64; k++) ((float *)place.pData)[k] = 0.5f + k;
            ID3D11DeviceContext_Unmap(context, (ID3D11Resource *)own, 0);
            if (i % 4 == 0) ID3D11DeviceContext_PSSetShaderResources(context, 0, 1, &from[1]);
            if (i % 32 == 0) ID3D11DeviceContext_PSSetShader(context, i % 64 ? programs[1] : ps, NULL, 0);
            ID3D11DeviceContext_Draw(context, 3, 0);
        }
        if (!finish(mark)) return;
    } while (counts(&things, 2000));
    fact("calls", "%u", (unsigned)(things.best / 1000));
    ID3D11DeviceContext_PSSetShaderResources(context, 0, 1, &none);
}

/* What the translator is told about the order in which a PC writes to its memory. The first is what Winlator sets in a new
   container, the second what it calls performance, and what the app calls fast translation. */
static const WCHAR *const ORDER[] = {L"FEX_TSOENABLED", L"FEX_VECTORTSOENABLED", L"FEX_MEMCPYSETTSOENABLED", L"FEX_HALFBARRIERTSOENABLED"};
static const WCHAR *const CHOICES[2][4] = {{L"1", L"0", L"0", L"1"}, {L"0", L"0", L"0", L"0"}};

/* One run of speed.c as a program of its own: the translator reads its settings only when a program begins. */
static void run(const char *name, int turn, int step, int threads, DWORD_PTR cores, const WCHAR *const *choice)
{
    static DWORD best[4];
    WCHAR program[MAX_PATH], line[MAX_PATH + 60], before[4][16];
    STARTUPINFOW start = {.cb = sizeof start};
    PROCESS_INFORMATION child;
    DWORD rounds = 0;
    messages();
    if (closed) return;
    if (draws) {
        bar(0.05f + (turn * 4 + step) * 0.8f / (TURNS * 4));
        IDXGISwapChain_Present(chain, 0, 0);
    }
    for (int i = 0; i < 4 && choice; i++) {
        if (!GetEnvironmentVariableW(ORDER[i], before[i], 16)) before[i][0] = 0;
        SetEnvironmentVariableW(ORDER[i], choice[i]);
    }
    GetModuleFileNameW(NULL, program, MAX_PATH);
    wsprintfW(line, L"\"%s\" speed %d %x 500", program, threads, (unsigned)cores);
    BOOL runs = CreateProcessW(program, line, NULL, NULL, FALSE, 0, NULL, NULL, &start, &child);
    for (int i = 0; i < 4 && choice; i++) SetEnvironmentVariableW(ORDER[i], before[i][0] ? before[i] : NULL);
    if (!runs) return;
    for (int look = 0; WaitForSingleObject(child.hProcess, 50) == WAIT_TIMEOUT; look++) {
        messages();
        if (closed || look > 400) TerminateProcess(child.hProcess, 0);
    }
    GetExitCodeProcess(child.hProcess, &rounds);
    CloseHandle(child.hProcess);
    CloseHandle(child.hThread);
    if (rounds > best[step] && rounds < 1u << 24) fact(name, "%lu", best[step] = rounds);
}

/* The cores that this program may use. Winlator decides that only after there is a window. */
static DWORD_PTR may_use(int *count)
{
    DWORD_PTR mine = 0, all = 0;
    GetProcessAffinityMask(GetCurrentProcess(), &mine, &all);
    *count = 0;
    for (DWORD_PTR left = mine; left; left >>= 1) *count += left & 1;
    fact("cores", "%d", *count);
    return mine;
}

static void processor(void)
{
    char order[8] = "", other[24] = "", *rest;
    int cores;
    DWORD size = 0;
    DWORD_PTR mine = may_use(&cores);
    GetEnvironmentVariableA("FEX_TSOENABLED", order, sizeof order);
    if (*order) fact("ordered", "%d", *order != '0');
    /* The app writes down the other cores that the game could have, such as "78 cool". */
    HANDLE in = CreateFileW(L"check.cores", GENERIC_READ, FILE_SHARE_READ, NULL, OPEN_EXISTING, 0, NULL);
    if (in != INVALID_HANDLE_VALUE) {
        ReadFile(in, other, sizeof other - 1, &size, NULL);
        CloseHandle(in);
    }
    DWORD_PTR others = strtoul(other, &rest, 16);
    /* In turns, so that something that lasts longer disturbs all of them alike. */
    for (int turn = 0; turn < TURNS; turn++) {
        run("one", turn, 0, 1, 0, NULL);
        if (*order) run("swapped", turn, 1, 1, 0, CHOICES[*order != '0']);
        if (others && others != mine) run(strstr(rest, "cool") ? "cool" : "full", turn, 2, 1, others, NULL);
        run("four", turn, 3, cores < 4 ? cores : 4, 0, NULL);
    }
}

void check(HINSTANCE self)
{
    int cores;
    fact("stage", "start");
    may_use(&cores);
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
    draws = picture(window);
    for (int i = 0; i < 20 && !(sound.dwFlags & WHDR_DONE); i++) Sleep(100);
    fact("sound", "%d", sound.dwFlags & WHDR_DONE ? 1 : 0);
    fact("stage", "speed");
    processor();
    if (draws) chip_speed();
    if (context) {
        ID3D11DeviceContext_ClearState(context);
        ID3D11DeviceContext_Flush(context);
    }
    fact("stage", "done");
    DestroyWindow(window);
}
