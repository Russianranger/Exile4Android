/* Test-only input provider for our own x64 probe. No other process loads this DLL. */
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <xinput.h>

__declspec(dllexport) DWORD WINAPI E4GetState(DWORD index, XINPUT_STATE *state)
{
    if (index || !state) return ERROR_DEVICE_NOT_CONNECTED;
    HANDLE f = CreateFileA("Z:\\session\\pad.bin", GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE,
                           NULL, OPEN_EXISTING, 0, NULL);
    if (f == INVALID_HANDLE_VALUE) return ERROR_DEVICE_NOT_CONNECTED;
    DWORD r = 0;
    BOOL ok = ReadFile(f, state, sizeof(*state), &r, NULL);
    CloseHandle(f);
    return ok && r == sizeof(*state) ? ERROR_SUCCESS : ERROR_DEVICE_NOT_CONNECTED;
}
