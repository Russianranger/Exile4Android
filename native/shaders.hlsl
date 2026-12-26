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
