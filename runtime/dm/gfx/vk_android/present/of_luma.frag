#version 450
// Built-in 2x Optical Flow FG v3 — Pass 1: 4x4 box-filtered RGB + Luma extraction into RGBA8 Level 0 pyramid.
// Preserving full RGB chroma alongside luma stops dark grass, dark rock, and dark armor from falsely cross-matching.
layout(set = 0, binding = 0) uniform sampler2D src_tex;
layout(push_constant) uniform P {
    vec4 inv_dst; // (1/dw, 1/dh, 1/sw, 1/sh)
} pc;
layout(location = 0) out vec4 o;

void main() {
    vec2 u = gl_FragCoord.xy * pc.inv_dst.xy;
    vec2 d = pc.inv_dst.xy * 0.25; // covers full 4x4 block at 720p and full 6x6 block at 1080p cleanly
    vec3 c = 0.25 * (
        texture(src_tex, u + vec2(-d.x, -d.y)).rgb +
        texture(src_tex, u + vec2( d.x, -d.y)).rgb +
        texture(src_tex, u + vec2(-d.x,  d.y)).rgb +
        texture(src_tex, u + vec2( d.x,  d.y)).rgb
    );
    float y = dot(c, vec3(0.299, 0.587, 0.114));
    o = vec4(c, y);
}
