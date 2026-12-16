#version 450
// Phase 3 Pre-HUD 3D Asynchronous Reprojection (Frame Warp) fullscreen fragment shader.
// Runs inside OP_DLSS (DLSS_COLOR + DLSS_DEPTH -> DLSS_OUTPUT) BEFORE Elden Ring draws its
// HUD, HP/FP/Stamina bars, compass, item slots, or menus — guaranteeing zero HUD movement.
// Uses the already-stored scene depth buffer (VK_ATTACHMENT_STORE_OP_STORE) for depth-guided
// parallax, third-person player-model masking, and disocclusion rejection with zero extra blits.

layout(set = 0, binding = 0) uniform sampler2D col_tex;
layout(set = 0, binding = 1) uniform sampler2D dep_tex;

layout(push_constant) uniform P {
    vec4 dst_rect;   // (dx, dy, 1.0/ow, 1.0/oh): gl_FragCoord -> normalized [0..1] viewport UV
    vec4 col_crop;   // (sx/sw, sy/sh, iw/sw, ih/sh): [0..1] viewport UV -> color texture UV
    vec4 col_clamp;  // half-texel-inset color texture UV bounds (u_min, v_min, u_max, v_max)
    vec4 dep_crop;   // (zsx/zw, zsy/zh, ziw/zw, zih/zh): [0..1] viewport UV -> depth texture UV
    vec4 dep_clamp;  // half-texel-inset depth texture UV bounds
    vec4 warp;       // (du, dv_tex, feather_uv, flags: 0=no depth, 1=depth, 2=depth+mask_debug)
    vec4 depth_cfg;  // (depth_inverted, z_near_lo, z_near_hi, origin_ll)
} pc;

layout(location = 0) out vec4 o;

float sample_closeness(vec2 u_norm) {
    vec2 duv = clamp(pc.dep_crop.xy + u_norm * pc.dep_crop.zw, pc.dep_clamp.xy, pc.dep_clamp.zw);
    float z = texture(dep_tex, duv).r;
    // Normalize so 0.0 = sky/far plane, 1.0 = near plane (handles both reversed-Z and standard-Z)
    return clamp(mix(1.0 - z, z, pc.depth_cfg.x), 0.0, 1.0);
}

void main() {
    vec2 u = (gl_FragCoord.xy - pc.dst_rect.xy) * pc.dst_rect.zw;
    vec2 u_top = vec2(u.x, pc.depth_cfg.w > 0.5 ? (1.0 - u.y) : u.y);

    float w_scale = 1.0;
    float fg_mask = 0.0;
    vec2 base_shift = pc.warp.xy;

    if (pc.warp.w > 0.5 && (abs(base_shift.x) > 1e-6 || abs(base_shift.y) > 1e-6 || pc.warp.w > 1.5)) {
        // 5-tap max-closeness dilation (~3 px) to prevent halo seams around player armor/weapons
        vec2 dr = vec2(0.0025, 0.0044);
        float c0 = sample_closeness(u);
        float c1 = sample_closeness(clamp(u + vec2( dr.x, 0.0), 0.0, 1.0));
        float c2 = sample_closeness(clamp(u + vec2(-dr.x, 0.0), 0.0, 1.0));
        float c3 = sample_closeness(clamp(u + vec2(0.0,  dr.y), 0.0, 1.0));
        float c4 = sample_closeness(clamp(u + vec2(0.0, -dr.y), 0.0, 1.0));
        float c_here = max(c0, max(max(c1, c2), max(c3, c4)));

        // Third-person player-model zone (center-lower screen where the Tarnished & Torrent sit)
        vec2 pe = (u_top - vec2(0.50, 0.64)) / vec2(0.22, 0.30);
        float player_zone = 1.0 - smoothstep(0.65, 1.15, length(pe));

        // Depth-guided parallax & foreground masking:
        // Distant world warps 100%; close foreground player model attenuates smoothly to 0%
        float fg_lo = mix(pc.depth_cfg.y, pc.depth_cfg.y * 0.55, player_zone);
        float fg_hi = mix(pc.depth_cfg.z, pc.depth_cfg.z * 0.70, player_zone);
        fg_mask = smoothstep(fg_lo, fg_hi, c_here);
        float min_w = mix(0.25, 0.0, player_zone);
        w_scale = mix(1.0, min_w, fg_mask);

        // Disocclusion guard: prevent background pixels near the player's shoulder/weapon from
        // sampling into closer foreground geometry (eliminates double-silhouette ghosting)
        vec2 w_prop = clamp(u + base_shift * w_scale, 0.0, 1.0);
        float c_dst = sample_closeness(w_prop);
        float disocc = 1.0 - smoothstep(0.010, 0.028, c_dst - c_here);
        w_scale *= disocc;
    }

    vec2 w = u + base_shift * w_scale;

    // Feathered border clamping if warp reaches past the active 3D viewport edge
    vec2 over = max(vec2(0.0) - w, max(w - vec2(1.0), vec2(0.0)));
    float edge_d = max(over.x, over.y);

    vec2 w_clamped = clamp(w, vec2(0.0), vec2(1.0));
    vec2 cuv = clamp(pc.col_crop.xy + w_clamped * pc.col_crop.zw, pc.col_clamp.xy, pc.col_clamp.zw);
    vec4 col = texture(col_tex, cuv);

    if (edge_d > 0.0) {
        float feather = smoothstep(0.0, max(pc.warp.z, 0.0005), edge_d);
        col.rgb = mix(col.rgb, col.rgb * 0.20, feather);
    }

    // Optional depth-mask diagnostic overlay (DM_VK_FRAME_WARP_DEBUG=2): subtle cyan tint on masked player/foreground
    if (pc.warp.w > 1.5 && fg_mask > 0.05) {
        col.rgb = mix(col.rgb, vec3(0.0, 0.85, 1.0), fg_mask * 0.35);
    }

    o = col;
}
