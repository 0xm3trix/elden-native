#version 450
// Built-in 2x Optical Flow FG v3 — Pass 2: 2x box pyramid downsample (RGBA8 RGB+Luma -> RGBA8).
layout(set = 0, binding = 0) uniform sampler2D src_tex;
layout(push_constant) uniform P {
    vec4 inv_dst; // (1/dw, 1/dh, 1/sw, 1/sh)
} pc;
layout(location = 0) out vec4 o;

void main() {
    vec2 u = gl_FragCoord.xy * pc.inv_dst.xy;
    vec2 d = pc.inv_dst.zw * 0.5;
    o = 0.25 * (
        texture(src_tex, u + vec2(-d.x, -d.y)) +
        texture(src_tex, u + vec2( d.x, -d.y)) +
        texture(src_tex, u + vec2(-d.x,  d.y)) +
        texture(src_tex, u + vec2( d.x,  d.y))
    );
}
