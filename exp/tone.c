/* Plays a quiet tone without an end, and writes how much of it has been played every second. */
#include <windows.h>
#include <mmsystem.h>
#include <math.h>
#include <stdio.h>
static LRESULT CALLBACK proc(HWND w, UINT m, WPARAM a, LPARAM b) { if (m == WM_DESTROY) PostQuitMessage(0); return DefWindowProcW(w, m, a, b); }
int WINAPI wWinMain(HINSTANCE self, HINSTANCE none, PWSTR arguments, int show)
{
    static short sound[48000 * 2];
    WNDCLASSW kind = {.lpfnWndProc = proc, .hInstance = self, .lpszClassName = L"POEWindowClass", .hbrBackground = (HBRUSH)(COLOR_WINDOW + 1)};
    RegisterClassW(&kind);
    CreateWindowW(L"POEWindowClass", L"Tone", WS_POPUP | WS_VISIBLE, 0, 0, 1280, 720, NULL, NULL, self, NULL);
    for (int i = 0; i < 48000; i++) sound[2 * i] = sound[2 * i + 1] = (short)(2000 * sin(i * 440 * 6.283185307 / 48000));
    WAVEFORMATEX f = {WAVE_FORMAT_PCM, 2, 48000, 192000, 4, 16, 0};
    HWAVEOUT out = NULL;
    MMRESULT r = waveOutOpen(&out, WAVE_MAPPER, &f, 0, 0, CALLBACK_NULL);
    WAVEHDR h = {.lpData = (char *)sound, .dwBufferLength = sizeof sound, .dwFlags = WHDR_BEGINLOOP | WHDR_ENDLOOP, .dwLoops = 100000};
    if (!r) r = waveOutPrepareHeader(out, &h, sizeof h);
    if (!r) r = waveOutWrite(out, &h, sizeof h);
    ULONGLONG begun = GetTickCount64();
    MSG m;
    for (int i = 0;; i++) {
        while (PeekMessageW(&m, NULL, 0, 0, PM_REMOVE)) { if (m.message == WM_QUIT) return 0; DispatchMessageW(&m); }
        if (i % 10 == 0) {
            MMTIME t = {.wType = TIME_SAMPLES};
            if (out) waveOutGetPosition(out, &t, sizeof t);
            FILE *o = fopen("tone.txt", "a");
            if (o) fprintf(o, "%llu ms: result %u, %.1f s played\n", GetTickCount64() - begun, r, t.u.sample / 48000.), fclose(o);
        }
        Sleep(100);
    }
}
