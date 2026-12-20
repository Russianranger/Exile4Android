/* Original x64 diagnostic. D3D11 render targets -> shared BGRA surface. */
#define WIN32_LEAN_AND_MEAN
#define COBJMACROS
#include <windows.h>
#include <d3d11.h>
#include <stdint.h>
#include <xinput.h>
#include <stdio.h>
#include <string.h>
#define W 320
#define H 180
#define LENGTH (32 + W*H*4)
#define CHECK(call) do { HRESULT hr = (call); if (FAILED(hr)) { fprintf(stderr, "graphics step %i failed %lx\n", __LINE__, (long)hr); return 5; } } while(0)

typedef DWORD (WINAPI *ReadPad)(DWORD, XINPUT_STATE *);

static void audio_fixture(void) {
    /* A single decaying noise click, signed mono PCM at 24 kHz. */
    FILE *file = fopen("Z:\\session\\click.raw", "wb");
    if (!file) return;
    uint32_t x = 11;
    for (int j=0;j<1920;j++) {
        x=1664525*x+1013904223;
        int16_t sample=((int)(x>>16)-32768)*(1920-j)/18000;
        fwrite(&sample, sizeof(sample),1,file);
    }
    fclose(file);
}

int main(int argc, char **argv) {
    if (argc>1 && !strcmp(argv[1],"check")) return sizeof(void*)==8 ? 37 : 1;
    HMODULE input=LoadLibraryA("e4input.dll");
    if (!input) return 2;
    ReadPad readpad=(ReadPad)(void*)GetProcAddress(input,"XInputGetState");
    if (!readpad) return 3;
    HANDLE f=CreateFileA("Z:\\session\\screen.bin",GENERIC_READ|GENERIC_WRITE,FILE_SHARE_READ|FILE_SHARE_WRITE,
                          NULL,CREATE_ALWAYS,FILE_ATTRIBUTE_NORMAL,NULL);
    if (f==INVALID_HANDLE_VALUE) return 4;
    HANDLE map=CreateFileMappingA(f,NULL,PAGE_READWRITE,0,LENGTH,NULL);
    if (!map) return 6;
    volatile LONG *meta=(volatile LONG *)MapViewOfFile(map,FILE_MAP_ALL_ACCESS,0,0,LENGTH);
    if (!meta) return 7;
    audio_fixture();
    ID3D11Device *device=NULL;
    ID3D11DeviceContext *ctx=NULL;
    D3D_FEATURE_LEVEL level=D3D_FEATURE_LEVEL_11_0;
    CHECK(D3D11CreateDevice(NULL,D3D_DRIVER_TYPE_HARDWARE,NULL,0,&level,1,D3D11_SDK_VERSION,&device,NULL,&ctx));
    D3D11_TEXTURE2D_DESC td={0};
    td.Width=W;td.Height=H;td.MipLevels=td.ArraySize=td.SampleDesc.Count=1;
    td.Format=DXGI_FORMAT_B8G8R8A8_UNORM;
    td.BindFlags=D3D11_BIND_RENDER_TARGET;
    ID3D11Texture2D *color=NULL,*bar=NULL,*staging=NULL;
    ID3D11RenderTargetView *background=NULL,*marker=NULL;
    CHECK(ID3D11Device_CreateTexture2D(device,&td,NULL,&color));
    CHECK(ID3D11Device_CreateTexture2D(device,&td,NULL,&bar));
    CHECK(ID3D11Device_CreateRenderTargetView(device,(ID3D11Resource*)color,NULL,&background));
    CHECK(ID3D11Device_CreateRenderTargetView(device,(ID3D11Resource*)bar,NULL,&marker));
    td.Usage=D3D11_USAGE_STAGING;td.BindFlags=0;td.CPUAccessFlags=D3D11_CPU_ACCESS_READ;
    CHECK(ID3D11Device_CreateTexture2D(device,&td,NULL,&staging));
    int count=(argc>1&&!strcmp(argv[1],"quick"))?24:480;
    int received=0;
    DWORD began=GetTickCount();
    for (int i=0;i<count;i++) {
        XINPUT_STATE state={0};
        int pad=readpad(0,&state)==ERROR_SUCCESS;
        if (pad && state.dwPacketNumber) received=1;
        const FLOAT bg[4]={.025f,.045f,.08f,1};
        const FLOAT glow[4]={state.Gamepad.wButtons?0.15f:0.96f,0.71f,state.Gamepad.wButtons?.8f:.26f,1};
        ID3D11DeviceContext_ClearRenderTargetView(ctx,background,bg);
        ID3D11DeviceContext_ClearRenderTargetView(ctx,marker,glow);
        int x=pad && state.Gamepad.sThumbLX ? 150+(state.Gamepad.sThumbLX*146/32768) : (i*3)%295;
        D3D11_BOX area={0,0,0,20,128,1};
        ID3D11DeviceContext_CopySubresourceRegion(ctx,(ID3D11Resource*)color,0,x,26,0,(ID3D11Resource*)bar,0,&area);
        ID3D11DeviceContext_CopyResource(ctx,(ID3D11Resource*)staging,(ID3D11Resource*)color);
        D3D11_MAPPED_SUBRESOURCE cpu;
        CHECK(ID3D11DeviceContext_Map(ctx,(ID3D11Resource*)staging,0,D3D11_MAP_READ,0,&cpu));
        InterlockedIncrement(&meta[0]);
        for (int y=0;y<H;y++) memcpy((char*)meta+32+W*4*y,(char*)cpu.pData+cpu.RowPitch*y,W*4);
        meta[1]=i+1;meta[2]=received;meta[3]=state.Gamepad.wButtons;meta[4]=GetTickCount()-began;
        InterlockedIncrement(&meta[0]);
        ID3D11DeviceContext_Unmap(ctx,(ID3D11Resource*)staging,0);
        Sleep(33);
    }
    ID3D11RenderTargetView_Release(marker);ID3D11RenderTargetView_Release(background);
    ID3D11Texture2D_Release(staging);ID3D11Texture2D_Release(color);ID3D11Texture2D_Release(bar);
    ID3D11DeviceContext_Release(ctx);ID3D11Device_Release(device);
    UnmapViewOfFile((void*)meta);CloseHandle(map);CloseHandle(f);FreeLibrary(input);
    printf("E4_RENDER frames=%d input=%d\n",count,received);return 0;
}
