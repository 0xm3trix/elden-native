#version 450
// Asynchronous Reprojection (Frame Warp) fullscreen fragment shader for Adreno 830 / Vulkan 1.3.
// Draws directly into the swapchain color attachment (COLOR_ATTACHMENT_OPTIMAL) to preserve UBWC,
// handling Android surface pre-rotation (g_pre), lower-left origin flip, feathered border clamping,
// and optional single-pass contrast-adaptive sharpening.

layout(set = 0, binding = 0) uniform sampler2D tex;

layout(push_constant) uniform P {
    ivec4 m;        // pre-rotation matrix rows (same convention as present_uv.h / RCAS)
    ivec2 t;        // pre-rotation translation (dx, dy)
    vec2  inv_dst;  // (1.0 / dw, 1.0 / dh): display-local pixel -> [0..1] display UV
    vec4  crop;     // (cx/tw, cy/th, cw/tw, ch/th); crop.y & crop.w handle lower-left origin
    vec4  clamp_uv; // half-texel-inset texture UV bounds (u_min, v_min, u_max, v_max)
    vec4  warp;     // (du, dv, feather_uv, sharp_strength)
    vec4  tex_inv;  // (1.0/tw, 1.0/th, debug_mode, 0.0)
} pc;

layout(location = 0) out vec4 o;

vec3 sample_clamped(vec2 uv) {
    return texture(tex, clamp(uv, pc.clamp_uv.xy, pc.clamp_uv.zw)).rgb;
}

void main() {
    ivec2 q = ivec2(gl_FragCoord.xy);
    vec2 dp = vec2(q.x * pc.m.xy + q.y * pc.m.zw + pc.t) + 0.5;
    vec2 u_disp = dp * pc.inv_dst;

    // Late 2D camera reprojection shift in display-local UV space (+x right, +y down)
    vec2 w = u_disp + pc.warp.xy;

    // Distance outside [0, 1] for feathered border clamping (prevents harsh edge streaking)
    vec2 over = max(vec2(0.0) - w, max(w - vec2(1.0), vec2(0.0)));
    float edge_d = max(over.x, over.y);

    vec2 w_clamped = clamp(w, vec2(0.0), vec2(1.0));
    vec2 suv = clamp(pc.crop.xy + w_clamped * pc.crop.zw, pc.clamp_uv.xy, pc.clamp_uv.zw);
    vec3 col = texture(tex, suv).rgb;

    // Optional lightweight single-pass contrast-adaptive sharpening (preserves Odin 3 sharpener without an extra pass)
    if (pc.warp.w > 0.001 && edge_d <= 0.0) {
        vec2 dx = vec2(pc.tex_inv.x, 0.0);
        vec2 dy = vec2(0.0, pc.tex_inv.y);
        vec3 n = sample_clamped(suv - dy);
        vec3 s = sample_clamped(suv + dy);
        vec3 l = sample_clamped(suv - dx);
        vec3 r = sample_clamped(suv + dx);
        vec3 mn = min(col, min(min(n, s), min(l, r)));
        vec3 mx = max(col, max(max(n, s), max(l, r)));
        vec3 amp = clamp(min(mn, 1.0 - mx) / max(mx, vec3(1e-4)), 0.0, 1.0);
        vec3 k = sqrt(amp) * (-0.18 * pc.warp.w);
        col = clamp((col + (n + s + l + r) * k) / (1.0 + 4.0 * k), 0.0, 1.0);
    }

    // Feathered border darkening when reprojection reaches past the captured viewport edge
    if (edge_d > 0.0) {
        float feather = smoothstep(0.0, max(pc.warp.z, 0.0005), edge_d);
        col = mix(col, col * 0.20, feather);
    }

    // Optional live debug status indicator (DM_VK_FRAME_WARP_DEBUG=1): bottom-right 10x10 px dot
    // debug_mode: 1.0 = armed/idle (blue), 2.0 = actively warping (green), 3.0 = bypassed R3/menu (amber)
    if (pc.tex_inv.z > 0.5) {
        vec2 corner = (1.0 - u_disp) / pc.inv_dst;
        if (corner.x >= 8.0 && corner.x <= 18.0 && corner.y >= 8.0 && corner.y <= 18.0) {
            if (pc.tex_inv.z > 2.5) col = vec3(1.0, 0.65, 0.0);      // amber: bypassed (R3 lock-on / menu)
            else if (pc.tex_inv.z > 1.5) col = vec3(0.15, 0.95, 0.3); // green: warping active
            else col = vec3(0.2, 0.55, 1.0);                          // blue: armed / idle
        }
    }

    o = vec4(col, 1.0);
}
