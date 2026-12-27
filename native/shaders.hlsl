cbuffer Now : register(b0) { float4 now; };   // Where the bar is, whether a button is pressed, and the size of the picture

float4 vs(uint i : SV_VertexID) : SV_Position
{
    return float4(i == 1 ? 3.0 : -1.0, i == 2 ? -3.0 : 1.0, 0.0, 1.0);
}

float4 ps(float4 p : SV_Position) : SV_Target
{
    float2 at = p.xy / now.zw;
    float3 bar = now.y > 0.5 ? float3(0.5, 0.85, 0.76) : float3(0.94, 0.76, 0.49);
    float3 back = float3(0.05, 0.08, 0.13) + 0.1 * (1.0 - at.y);
    return float4(abs(at.x - now.x) < 0.02 ? bar : back, 1.0);
}

Texture2D<float4> before : register(t0);
SamplerState between : register(s0);

// 128 times a multiplication and an addition for four numbers each, one after the other. "now" keeps the compiler from
// knowing any of them.
#define TWO a = a * now + b; b = b * now.wzyx + a;
#define EIGHT TWO TWO TWO TWO
#define SIXTEEN EIGHT EIGHT

float4 sums(float4 p : SV_Position) : SV_Target
{
    float4 a = p.xyxy * 0.001, b = before.Load(int3(p.xy, 0));
    for (int i = 0; i < 8; i++) { SIXTEEN }
    return a + b;
}

// 16 looks at the picture before, each between four dots.
#define LOOK(x, y) + before.SampleLevel(between, at + float2(x, y) * now.xy, 0)

float4 looks(float4 p : SV_Position) : SV_Target
{
    float2 at = p.xy * now.zw;
    return (0
        LOOK(1.5, 0.5) LOOK(-1.5, 0.5) LOOK(0.5, 1.5) LOOK(0.5, -1.5) LOOK(3.5, 1.5) LOOK(-3.5, 1.5) LOOK(1.5, 3.5) LOOK(1.5, -3.5)
        LOOK(5.5, 2.5) LOOK(-5.5, 2.5) LOOK(2.5, 5.5) LOOK(2.5, -5.5) LOOK(7.5, 3.5) LOOK(-7.5, 3.5) LOOK(3.5, 7.5) LOOK(3.5, -7.5)) * 0.0625;
}
