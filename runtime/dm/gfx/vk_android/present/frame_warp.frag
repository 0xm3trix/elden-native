#version 450
// Asynchronous Reprojection (Frame Warp) fullscreen fragment shader for Adreno 830 / Vulkan 1.3.
// Draws directly into the swapchain color attachment (COLOR_ATTACHMENT_OPTIMAL) AFTER all
// game 3D rendering and post-processing (preserving UBWC, motion blur, bloom, and character
// silhouettes with zero jitter), with feathered screen-space HUD protection so Elden Ring's
// HP/FP/Stamina bars, compass, item slots, boss bar, and rune counter stay 100% locked.

layout(set = 0, binding = 0) uniform sampler2D tex;

layout(push_constant) uniform P {
    ivec4 m;        // pre-rotation matrix rows (same convention as present_uv.h / RCAS)
    ivec2 t;        // pre-rotation translation (dx, dy)
    vec2  inv_dst;  // (1.0 / dw, 1.0 / dh): display-local pixel -> [0..1] display UV
    vec4  crop;     // (cx/tw, cy/th, cw/tw, ch/th); crop.y & crop.w handle lower-left origin
    vec4  clamp_uv; // half-texel-inset texture UV bounds (u_min, v_min, u_max, v_max)
    vec4  warp;     // (du, dv, feather_uv, sharp_strength)
    vec4  tex_inv;  // (1.0/tw, 1.0/th, debug_mode, hud_mask_enable)
} pc;

layout(location = 0) out vec4 o;

vec3 sample_clamped(vec2 uv) {
    return texture(tex, clamp(uv, pc.clamp_uv.xy, pc.clamp_uv.zw)).rgb;
}

// Smooth signed-box mask: 1.0 inside [bmin, bmax], smoothly feathering to 0.0 over `f` outside
float hud_box(vec2 p, vec2 bmin, vec2 bmax, float f) {
    vec2 d = max(bmin - p, p - bmax);
    float dist = max(d.x, d.y);
    return 1.0 - smoothstep(0.0, f, dist);
}

// Elden Ring 16:9 HUD protection mask (tight boxes + wide 0.075 UV feather -> max spatial stretch <= 11%, no rubber warp!)
float er_hud_mask(vec2 u) {
    float f = 0.075;
    float m = 0.0;
    m = max(m, hud_box(u, vec2(0.00, 0.00), vec2(0.54, 0.090), f)); // Top-left HP/FP/Stamina/Great Rune
    m = max(m, hud_box(u, vec2(0.39, 0.09), vec2(0.61, 0.135), f)); // Top-center compass
    m = max(m, hud_box(u, vec2(0.00, 0.68), vec2(0.18, 1.00),  f)); // Bottom-left equipment slots
    m = max(m, hud_box(u, vec2(0.84, 0.89), vec2(1.00, 1.00),  f)); // Bottom-right rune counter
    return m;
}

void main() {
    ivec2 q = ivec2(gl_FragCoord.xy);
    vec2 dp = vec2(q.x * pc.m.xy + q.y * pc.m.zw + pc.t) + 0.5;
    vec2 u_disp = dp * pc.inv_dst;

    // Attenuate warp smoothly to 0.0 over Elden Ring HUD regions so UI never slides side-to-side
    float hud = pc.tex_inv.w > 0.5 ? er_hud_mask(u_disp) : 0.0;
    vec2 eff_warp = pc.warp.xy * (1.0 - hud);

    // Late 2D camera reprojection shift in display-local UV space (+x right, +y down)
    vec2 w = u_disp + eff_warp;

    // Distance outside [0, 1] for feathered border clamping (prevents harsh edge streaking)
    vec2 over = max(vec2(0.0) - w, max(w - vec2(1.0), vec2(0.0)));
    float edge_d = max(over.x, over.y);

    vec2 w_clamped = clamp(w, vec2(0.0), vec2(1.0));
    vec2 suv = clamp(pc.crop.xy + w_clamped * pc.crop.zw, pc.clamp_uv.xy, pc.clamp_uv.zw);
    vec3 col = texture(tex, suv).rgb;

    // Exact AMD FidelityFX RCAS (luma-guided anti-ringing sharpening, matching standalone rcas_copy() 1:1!)
    // Preserves DM_VK_PRESENT_SHARP=1..100 at exact display/source pixel pitch with zero extra render pass.
    if (pc.warp.w > 0.001 && edge_d <= 0.0) {
        vec2 dx = vec2(pc.tex_inv.x, 0.0);
        vec2 dy = vec2(0.0, pc.tex_inv.y);
        vec3 n = sample_clamped(suv - dy);
        vec3 s = sample_clamped(suv + dy);
        vec3 l = sample_clamped(suv - dx);
        vec3 r = sample_clamped(suv + dx);

        // AMD RCAS noise attenuation in luma
        float bL = dot(n,   vec3(0.25, 0.5, 0.25));
        float dL = dot(l,   vec3(0.25, 0.5, 0.25));
        float eL = dot(col, vec3(0.25, 0.5, 0.25));
        float fL = dot(r,   vec3(0.25, 0.5, 0.25));
        float hL = dot(s,   vec3(0.25, 0.5, 0.25));
        float nz = 0.25 * (bL + dL + fL + hL) - eL;
        float mxL = max(max(bL, dL), max(eL, max(fL, hL)));
        float mnL = min(min(bL, dL), min(eL, min(fL, hL)));
        nz = clamp(abs(nz) / max(mxL - mnL, 1e-4), 0.0, 1.0);
        nz = -0.5 * nz + 1.0;

        // Per-channel min/max anti-ringing lobe (FSR_RCAS_LIMIT = 0.1875)
        vec3 mn4 = min(min(n, s), min(l, r));
        vec3 mx4 = max(max(n, s), max(l, r));
        vec3 hitMin = min(mn4, col) / max(4.0 * mx4, vec3(1e-4));
        vec3 hitMax = (1.0 - max(mx4, col)) / min(4.0 * mn4 - 4.0, vec3(-1e-4));
        vec3 lobeRGB = max(-hitMin, hitMax);
        float lobe = max(-0.1875, min(max(lobeRGB.r, max(lobeRGB.g, lobeRGB.b)), 0.0)) * pc.warp.w * nz;
        col = clamp((col + (n + s + l + r) * lobe) / (1.0 + 4.0 * lobe), 0.0, 1.0);
    }

    // Feathered border darkening when reprojection reaches past the captured viewport edge
    if (edge_d > 0.0) {
        float feather = smoothstep(0.0, max(pc.warp.z, 0.0005), edge_d);
        col = mix(col, col * 0.20, feather);
    }

    // Optional live debug visualization:
    // DM_VK_FRAME_WARP_DEBUG=1: status dot (blue=idle, green=warping, amber=bypassed)
    // DM_VK_FRAME_WARP_DEBUG=2: status dot + subtle cyan tint on HUD-protected zones
    if (pc.tex_inv.z > 0.5) {
        if (pc.tex_inv.z > 3.5 && hud > 0.05) {
            col = mix(col, vec3(0.0, 0.85, 1.0), hud * 0.22);
        }
        vec2 corner = (1.0 - u_disp) / pc.inv_dst;
        if (corner.x >= 8.0 && corner.x <= 18.0 && corner.y >= 8.0 && corner.y <= 18.0) {
            float st = mod(pc.tex_inv.z, 4.0);
            if (st > 2.5) col = vec3(1.0, 0.65, 0.0);
            else if (st > 1.5) col = vec3(0.15, 0.95, 0.3);
            else col = vec3(0.2, 0.55, 1.0);
        }
    }

    o = vec4(col, 1.0);
}
