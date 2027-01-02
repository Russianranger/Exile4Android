/*
 * Stands in for the game's Windows program where the real one cannot run: a window that counts, notes how it was started,
 * and ends the way how.txt beside it says:
 *
 *   for <seconds>      closes by itself
 *   rush <seconds>     the same, and it shows pictures as fast as it may
 *   crash <seconds>    ends as if it had read from nowhere
 *   again <seconds>    starts itself anew, once, and closes
 *   deaf               does not listen when it is asked to close
 *   (nothing)          runs until it is asked to close
 *
 * It also notes what the player does: keys, letters, the buttons of the mouse, and the controller.
 *
 * Built with -DFRAMES it shows its window through Vulkan, thirty pictures a second, which is how the game's own pictures reach
 * the screen with both of its renderers. That needs the Vulkan headers.
 */
#define WIN32_LEAN_AND_MEAN
#include <winsock2.h>
#include <ws2tcpip.h>
#include <windows.h>
#include <mmsystem.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <tlhelp32.h>
#include <xinput.h>

static int ticks, keys, deaf, left, right, wheel, letters;
static volatile int pads, axes[6];
static POINT at;
static WCHAR typed[40], buttons[200];
static char reached[200];

static LRESULT CALLBACK proc(HWND window, UINT message, WPARAM a, LPARAM b)
{
    PAINTSTRUCT paint;
    char text[160];
    switch (message) {
    case WM_TIMER:
        ticks++;
#ifndef FRAMES
        InvalidateRect(window, NULL, FALSE);
#endif
        return 0;
    case WM_KEYDOWN: keys++; return 0;
    case WM_CHAR: if (a >= ' ' && letters < 39) typed[letters++] = (WCHAR)a; return 0;
    case WM_LBUTTONDOWN: left++, at.x = (short)LOWORD(b), at.y = (short)HIWORD(b); return 0;
    case WM_RBUTTONDOWN: right++; return 0;
    case WM_MOUSEWHEEL: wheel += (short)HIWORD(a) / WHEEL_DELTA; return 0;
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

#ifdef FRAMES
#define VK_NO_PROTOTYPES
#define VK_USE_PLATFORM_WIN32_KHR
#include <vulkan/vulkan.h>
#define CALLS(X) X(CreateInstance) X(EnumeratePhysicalDevices) X(CreateWin32SurfaceKHR) X(GetPhysicalDeviceSurfaceSupportKHR) \
    X(GetPhysicalDeviceSurfaceCapabilitiesKHR) X(GetPhysicalDeviceSurfaceFormatsKHR) X(CreateDevice) X(GetDeviceQueue) X(CreateSwapchainKHR) \
    X(GetSwapchainImagesKHR) X(CreateCommandPool) X(AllocateCommandBuffers) X(BeginCommandBuffer) X(CmdPipelineBarrier) X(CmdClearColorImage) \
    X(EndCommandBuffer) X(AcquireNextImageKHR) X(QueueSubmit) X(QueueWaitIdle) X(QueuePresentKHR)
#define DECLARE(name) static PFN_vk##name vk##name;
CALLS(DECLARE)
static VkInstance instance;
static VkDevice gpu;
static VkQueue queue;
static VkSwapchainKHR chain;
static VkCommandBuffer fill[8];

/* Everything up to the first picture. Returns the step that failed, or 0. */
static int begin(HINSTANCE self, HWND window)
{
    HMODULE library = LoadLibraryW(L"vulkan-1.dll");
    PFN_vkGetInstanceProcAddr get = library ? (PFN_vkGetInstanceProcAddr)(void *)GetProcAddress(library, "vkGetInstanceProcAddr") : NULL;
    if (!get) return 1;
    const char *layers[] = {"VK_KHR_surface", "VK_KHR_win32_surface"}, *more[] = {"VK_KHR_swapchain"};
    vkCreateInstance = (PFN_vkCreateInstance)get(NULL, "vkCreateInstance");
    if (vkCreateInstance(&(VkInstanceCreateInfo){.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO, .enabledExtensionCount = 2, .ppEnabledExtensionNames = layers}, NULL, &instance)) return 2;
#define FIND(name) if (!(vk##name = (PFN_vk##name)get(instance, "vk" #name)) && strcmp(#name, "CreateInstance")) return 3;
    CALLS(FIND)
    VkPhysicalDevice chip;
    VkSurfaceKHR surface;
    VkSurfaceCapabilitiesKHR can;
    VkSurfaceFormatKHR format[32];
    VkImage images[8];
    VkCommandPool pool;
    VkBool32 fits = 0;
    uint32_t count = 1, formats = 32, pictures = 8;
    float first = 1;
    if (vkEnumeratePhysicalDevices(instance, &count, &chip) < 0 || !count) return 4;
    if (vkCreateWin32SurfaceKHR(instance, &(VkWin32SurfaceCreateInfoKHR){.sType = VK_STRUCTURE_TYPE_WIN32_SURFACE_CREATE_INFO_KHR, .hinstance = self, .hwnd = window}, NULL, &surface)) return 5;
    if (vkGetPhysicalDeviceSurfaceSupportKHR(chip, 0, surface, &fits) || !fits) return 6;
    if (vkGetPhysicalDeviceSurfaceCapabilitiesKHR(chip, surface, &can) || vkGetPhysicalDeviceSurfaceFormatsKHR(chip, surface, &formats, format) < 0 || !formats) return 7;
    if (vkCreateDevice(chip, &(VkDeviceCreateInfo){.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO, .queueCreateInfoCount = 1,
            .pQueueCreateInfos = &(VkDeviceQueueCreateInfo){.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO, .queueCount = 1, .pQueuePriorities = &first},
            .enabledExtensionCount = 1, .ppEnabledExtensionNames = more}, NULL, &gpu)) return 8;
    vkGetDeviceQueue(gpu, 0, 0, &queue);
    if (vkCreateSwapchainKHR(gpu, &(VkSwapchainCreateInfoKHR){.sType = VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR, .surface = surface,
            .minImageCount = can.minImageCount > 3 ? can.minImageCount : 3, .imageFormat = format[0].format, .imageColorSpace = format[0].colorSpace,
            .imageExtent = can.currentExtent, .imageArrayLayers = 1, .imageUsage = VK_IMAGE_USAGE_TRANSFER_DST_BIT, .preTransform = can.currentTransform,
            .compositeAlpha = VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR, .presentMode = VK_PRESENT_MODE_FIFO_KHR, .clipped = 1}, NULL, &chain)) return 9;
    if (vkGetSwapchainImagesKHR(gpu, chain, &pictures, images) < 0) return 10;
    if (vkCreateCommandPool(gpu, &(VkCommandPoolCreateInfo){.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO}, NULL, &pool)) return 11;
    if (vkAllocateCommandBuffers(gpu, &(VkCommandBufferAllocateInfo){.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO, .commandPool = pool, .commandBufferCount = pictures}, fill)) return 12;
    for (uint32_t i = 0; i < pictures; i++) {
        const VkImageSubresourceRange all = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        VkImageMemoryBarrier turn = {.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER, .dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT,
            .newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, .srcQueueFamilyIndex = ~0u, .dstQueueFamilyIndex = ~0u, .image = images[i], .subresourceRange = all};
        vkBeginCommandBuffer(fill[i], &(VkCommandBufferBeginInfo){.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO});
        vkCmdPipelineBarrier(fill[i], VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, NULL, 0, NULL, 1, &turn);
        vkCmdClearColorImage(fill[i], images[i], VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, &(VkClearColorValue){.float32 = {.1f, .2f, .2f + .2f * i, 1}}, 1, &all);
        turn.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT, turn.dstAccessMask = 0;
        turn.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, turn.newLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
        vkCmdPipelineBarrier(fill[i], VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, 0, 0, NULL, 0, NULL, 1, &turn);
        if (vkEndCommandBuffer(fill[i])) return 13;
    }
    return 0;
}

/* Without a semaphore or a fence, although Vulkan asks for one of them: SwiftShader, which draws where there is no graphics
   chip, cannot share them with Winlator's layer, and that crashes or fails. Both work without. */
static void frame(void)
{
    uint32_t next = 0;
    if (vkAcquireNextImageKHR(gpu, chain, 1000000000, VK_NULL_HANDLE, VK_NULL_HANDLE, &next) < 0) return;
    vkQueueSubmit(queue, 1, &(VkSubmitInfo){.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO, .commandBufferCount = 1, .pCommandBuffers = &fill[next]}, VK_NULL_HANDLE);
    vkQueueWaitIdle(queue);
    vkQueuePresentKHR(queue, &(VkPresentInfoKHR){.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR, .swapchainCount = 1, .pSwapchains = &chain, .pImageIndices = &next});
}
#endif

/* Plays silence without an end, as a game does that has nothing to say. For Android that is sound like any other. */
static MMRESULT sound(void)
{
    static short silence[4410 * 2];
    static WAVEHDR loop = {.lpData = (char *)silence, .dwBufferLength = sizeof silence, .dwLoops = 0x7fffffff};
    WAVEFORMATEX plain = {WAVE_FORMAT_PCM, 2, 44100, 176400, 4, 16, 0};
    HWAVEOUT out;
    MMRESULT failed = waveOutOpen(&out, WAVE_MAPPER, &plain, 0, 0, CALLBACK_NULL);
    if (failed || (failed = waveOutPrepareHeader(out, &loop, sizeof loop))) return failed;
    loop.dwFlags |= WHDR_BEGINLOOP | WHDR_ENDLOOP;
    return waveOutWrite(out, &loop, sizeof loop);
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

/* The controller, as a game asks for it again and again: every new button in turn, and how far the rest went. This has a
   thread of its own, because a note takes longer than a thumb stays on a button. */
static DWORD WINAPI hands(void *none)
{
    XINPUT_STATE state;
    WORD before = 0;
    HMODULE library = LoadLibraryW(L"xinput1_4.dll");
    DWORD (WINAPI *ask)(DWORD, XINPUT_STATE *) = library ? (void *)GetProcAddress(library, "XInputGetState") : NULL;
    DWORD (WINAPI *shake)(DWORD, XINPUT_VIBRATION *) = library ? (void *)GetProcAddress(library, "XInputSetState") : NULL;
    for (; ask && shake; Sleep(10)) {
        if (ask(0, &state)) continue;
        pads = 1;
        XINPUT_GAMEPAD *now = &state.Gamepad;
        int here[] = {now->sThumbLX, now->sThumbLY, now->sThumbRX, now->sThumbRY, now->bLeftTrigger, now->bRightTrigger};
        for (int i = 0; i < 6; i++) if (abs(here[i]) > abs(axes[i])) axes[i] = here[i];
        size_t length = wcslen(buttons);
        if (now->wButtons & ~before && length < 180) swprintf(buttons + length, 10, length ? L" %x" : L"%x", now->wButtons & ~before);
        /* While this one is down it shakes. */
        BOOL on = now->wButtons & XINPUT_GAMEPAD_Y;
        if ((now->wButtons ^ before) & XINPUT_GAMEPAD_Y) shake(0, &(XINPUT_VIBRATION){on ? 0xffff : 0, on ? 0x8000 : 0});
        before = now->wButtons;
    }
    (void)none;
    return 0;
}

/* How it was started, and what it would find. */
static void note(HWND window, HRESULT graphics, MMRESULT silent)
{
    DWORD_PTR mine = 0, all = 0;
    WCHAR folder[600], path[700], line[400];
    GetCurrentDirectoryW(600, folder);
    GetProcessAffinityMask(GetCurrentProcess(), &mine, &all);
    FILE *out = _wfopen(L"started.new", L"w, ccs=UTF-8"), *in;
    if (!out) return;
    fwprintf(out, L"command=%ls\nfolder=%ls\nfront=%d\nkeys=%d\ncores=%llx\n", GetCommandLineW(), folder, GetForegroundWindow() == window, keys, (unsigned long long)mine);
    fwprintf(out, L"dxvk log=%hs\ngraphics=%08lx\nservers=%hs\n", getenv("DXVK_LOG_PATH") ? getenv("DXVK_LOG_PATH") : "none", (unsigned long)graphics, reached);
    /* Whether FEX keeps the memory in the order of a PC's processor, which costs time. */
    fwprintf(out, L"ordered=%hs\nsound=%u\n", getenv("FEX_TSOENABLED") ? getenv("FEX_TSOENABLED") : "unknown", silent);
    fwprintf(out, L"clicks=%d %d %d\nat=%ld %ld\ntyped=%ls\npad=%d\nbuttons=%ls\n", left, right, wheel, at.x, at.y, typed, pads, buttons);
    fwprintf(out, L"sticks=%d %d %d %d\ntriggers=%d %d\n", axes[0], axes[1], axes[2], axes[3], axes[4], axes[5]);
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
    MMRESULT silent = sound();
    reach();
    UINT pace = 100;
#ifdef FRAMES
    graphics = begin(self, window);   /* Has its own numbers in the note. */
    pace = strcmp(how, "rush") ? 33 : 1;
#endif
    SetTimer(window, 1, pace, NULL);
    CloseHandle(CreateThread(NULL, 0, hands, NULL, 0, NULL));
    while (GetMessageW(&message, NULL, 0, 0) > 0) {
        TranslateMessage(&message);
        DispatchMessageW(&message);
        if (message.message != WM_TIMER) continue;
#ifdef FRAMES
        if (!graphics) frame();
#endif
        if (ticks % 20 == 10) note(window, graphics, silent);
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
