/* Shows about thirty pictures a second through OpenGL. */
#include <windows.h>
#include <GL/gl.h>
#include <stdio.h>
static void step(const char *what, long long n) { FILE *f = fopen("steps.txt", "a"); if (f) fprintf(f, "%s=%lld ", what, n), fclose(f); }
static LRESULT CALLBACK proc(HWND w, UINT m, WPARAM a, LPARAM b) { if (m == WM_DESTROY) PostQuitMessage(0); return DefWindowProcW(w, m, a, b); }
int WINAPI wWinMain(HINSTANCE self, HINSTANCE none, PWSTR arguments, int show)
{
    WNDCLASSW kind = {.lpfnWndProc = proc, .hInstance = self, .lpszClassName = L"POEWindowClass", .style = CS_OWNDC};
    RegisterClassW(&kind);
    HWND window = CreateWindowW(L"POEWindowClass", L"GL", WS_POPUP | WS_VISIBLE, 0, 0, 1280, 720, NULL, NULL, self, NULL);
    HDC dc = GetDC(window);
    PIXELFORMATDESCRIPTOR f = {.nSize = sizeof f, .nVersion = 1, .dwFlags = PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL | PFD_DOUBLEBUFFER, .iPixelType = PFD_TYPE_RGBA, .cColorBits = 32, .cDepthBits = 24};
    int n = ChoosePixelFormat(dc, &f);
    step("format", n);
    step("set", SetPixelFormat(dc, n, &f));
    HGLRC gl = wglCreateContext(dc);
    step("context", !!gl);
    step("current", wglMakeCurrent(dc, gl));
    FILE *o = fopen("steps.txt", "a");
    fprintf(o, "renderer=%s ", gl ? (const char *)glGetString(GL_RENDERER) : "none"), fclose(o);
    ULONGLONG begun = GetTickCount64();
    MSG m;
    for (int i = 0; GetTickCount64() - begun < 60000; i++) {
        while (PeekMessageW(&m, NULL, 0, 0, PM_REMOVE)) DispatchMessageW(&m);
        glClearColor(.1f, .2f, (i % 30) / 30.f, 1), glClear(GL_COLOR_BUFFER_BIT);
        int r = SwapBuffers(dc);
        if (i < 2) step("swap", r);
        Sleep(33);
    }
    return 0;
}
