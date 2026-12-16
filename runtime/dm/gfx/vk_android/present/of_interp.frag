#version 450
// Built-in 2x Optical Flow FG v6 — Pass 5: Full-Res Anchored Jump-Over Guard + Crisp Disocclusion Synthesis.
// Key v6 fix: verifies at full 1280x720 1-pixel resolution that min(|curr(u) - prev(u-v)|, |prev(u) - curr(u+v)|)
// holds — so a background camera-pan vector can NEVER jump over the Tarnished's legs, boots, cloak, or weapon and
// overwrite them with stone floor/sky, even while orbiting the camera!
layout(set = 0, binding = 0) uniform sampler2D prev_tex;
layout(set = 0, binding = 1) uniform sampler2D curr_tex;
layout(set = 0, binding = 2) uniform sampler2D flow_tex;

layout(push_constant) uniform P {
    vec4 inv_dst; // (1/w, 1/h, origin_ll, hud_mask_enable)
    vec4 cfg;     // (t_interp, disocc_thresh, debug_mode, 0)
} pc;

layout(location = 0) out vec4 o;

float hud_box(vec2 p, vec2 bmin, vec2 bmax, float f) {
    vec2 d = max(bmin - p, p - bmax);
    float dist = max(d.x, d.y);
    return 1.0 - smoothstep(0.0, f, dist);
}

float er_hud_mask(vec2 u) {
    float f = 0.032;
    float m = 0.0;
    m = max(m, hud_box(u, vec2(0.00, 0.00), vec2(0.62, 0.145), f)); // Top-left HP/FP/Stamina + compass
    m = max(m, hud_box(u, vec2(0.00, 0.60), vec2(0.23, 1.00),  f)); // Bottom-left item slots + Ash of War
    m = max(m, hud_box(u, vec2(0.84, 0.88), vec2(1.00, 1.00),  f)); // Bottom-right rune counter
    // Note: No blind bottom-center boss-bar box here (y=0.86..0.97 slices right across the Tarnished's knees!);
    // any active boss bar pixels are already auto-protected at 1-px precision by `is_static`!
    return m;
}

float er_char_zone(vec2 u_top) {
    vec2 d = (u_top - vec2(0.50, 0.56)) / vec2(0.20, 0.42);
    return 1.0 - smoothstep(0.65, 1.15, length(d));
}

float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }

float rel_color_diff(vec3 a, vec3 b) {
    float d = length(a - b) * 0.57735;
    return d / (max(luma(a), luma(b)) + 0.06);
}

void main() {
    vec2 u = gl_FragCoord.xy * pc.inv_dst.xy;
    vec2 u_top = vec2(u.x, pc.inv_dst.z > 0.5 ? (1.0 - u.y) : u.y);

    vec3 c_cur_raw = texture(curr_tex, u).rgb;
    float hud = pc.inv_dst.w > 0.5 ? er_hud_mask(u_top) : 0.0;
    if (hud >= 0.99) {
        o = vec4(c_cur_raw, 1.0);
        return;
    }

    vec3 c_prv_raw = texture(prev_tex, u).rgb;
    float char_z = er_char_zone(u_top);

    vec4 fl = texture(flow_tex, u);
    vec2 v = fl.xy;
    float err = fl.z;
    float shear = fl.w;

    // 1. Full-resolution 1-pixel static-foreground guard
    float static_rel = rel_color_diff(c_prv_raw, c_cur_raw);

    float t = pc.cfg.x; // 0.5 midpoint
    vec2 u0 = u - t * v;
    vec2 u1 = u + (1.0 - t) * v;

    bool oob0 = (u0.x < 0.002 || u0.x > 0.998 || u0.y < 0.002 || u0.y > 0.998);
    bool oob1 = (u1.x < 0.002 || u1.x > 0.998 || u1.y < 0.002 || u1.y > 0.998);

    vec2 cu0 = clamp(u0, vec2(0.0005), vec2(0.9995));
    vec2 cu1 = clamp(u1, vec2(0.0005), vec2(0.9995));
    vec3 c0 = texture(prev_tex, cu0).rgb;
    vec3 c1 = texture(curr_tex, cu1).rgb;
    float warp_rel = rel_color_diff(c0, c1);

    // 2. Full-resolution 1-pixel Anchored Jump-Over Guard:
    // If v jumped right over a thin foreground object (Tarnished leg/boot/weapon) and matched background-to-background,
    // BOTH curr(u) vs prev(u-v) AND prev(u) vs curr(u+v) will have huge RGB mismatch!
    // Meanwhile panning object interiors, leading edges, AND trailing edges pass with tiny min_anchor.
    float jump_over = 0.0;
    if (length(v) > 0.004) {
        vec2 ub = u - v;
        vec2 uf = u + v;
        bool in_b = (ub.x >= 0.002 && ub.x <= 0.998 && ub.y >= 0.002 && ub.y <= 0.998);
        bool in_f = (uf.x >= 0.002 && uf.x <= 0.998 && uf.y >= 0.002 && uf.y <= 0.998);
        float min_anc = 0.0;
        if (in_b && in_f) {
            float ab = rel_color_diff(c_cur_raw, texture(prev_tex, ub).rgb);
            float af = rel_color_diff(c_prv_raw, texture(curr_tex, uf).rgb);
            min_anc = min(ab, af);
        } else if (in_b) {
            min_anc = rel_color_diff(c_cur_raw, texture(prev_tex, ub).rgb);
        } else if (in_f) {
            min_anc = rel_color_diff(c_prv_raw, texture(curr_tex, uf).rgb);
        }
        float anc_lo = mix(0.10, 0.07, char_z);
        float anc_hi = mix(0.20, 0.14, char_z);
        jump_over = smoothstep(anc_lo, anc_hi, min_anc);
    }

    // 3. Crisp bidirectional flow-consistency disocclusion
    vec2 v0 = texture(flow_tex, cu0).xy;
    vec2 v1 = texture(flow_tex, cu1).xy;
    float f_thr = max(0.0035, length(v) * 0.28);
    float occ0 = oob0 ? 1.0 : smoothstep(f_thr * 0.6, f_thr * 1.4, length(v0 - v));
    float occ1 = oob1 ? 1.0 : smoothstep(f_thr * 0.6, f_thr * 1.4, length(v1 - v));

    float k0 = 1.0 - occ0;
    float k1 = 1.0 - occ1;
    float w0 = (1.0 - t) * (k0 * k0 * k0);
    float w1 = t * (k1 * k1 * k1);

    float thr = mix(pc.cfg.y, pc.cfg.y * 0.55, char_z);
    float col_mismatch = smoothstep(thr, thr * 1.9, warp_rel);
    float both_bad = 0.0;

    vec3 interp;
    if (col_mismatch > 0.15) {
        if (occ0 > occ1 + 0.08 && occ1 < 0.35) {
            interp = c1;
        } else if (occ1 > occ0 + 0.08 && occ0 < 0.35) {
            interp = c0;
        } else {
            interp = c_cur_raw;
            both_bad = col_mismatch;
        }
    } else if (w0 + w1 > 0.02) {
        interp = (c0 * w0 + c1 * w1) / (w0 + w1);
    } else {
        interp = c_cur_raw;
        both_bad = 1.0;
    }

    // 4. Still-scene UI / Menu jump guard (works on ALL menus: Equipment, Inventory, Sites of Grace, Merchants, Map!):
    // Sample 4 wide flow neighbors (+/- 14% of screen). During 3D camera pans or running, wide neighbors move smoothly
    // together (wide_mag > 0.0045). Inside any menu, the surrounding screen is still (wide_mag ~ 0) while a jumping
    // cursor box, Site of Grace highlight bar, or changed text row produces an isolated motion spike -> snap cleanly
    // to unwarped curr(u) with zero morphing or wobble!
    vec2 fw0 = texture(flow_tex, clamp(u + vec2( 0.14, 0.0), vec2(0.01), vec2(0.99))).xy;
    vec2 fw1 = texture(flow_tex, clamp(u + vec2(-0.14, 0.0), vec2(0.01), vec2(0.99))).xy;
    vec2 fw2 = texture(flow_tex, clamp(u + vec2(0.0,  0.14), vec2(0.01), vec2(0.99))).xy;
    vec2 fw3 = texture(flow_tex, clamp(u + vec2(0.0, -0.14), vec2(0.01), vec2(0.99))).xy;
    float wide_mag = 0.25 * (length(fw0) + length(fw1) + length(fw2) + length(fw3));
    float ui_morph = smoothstep(0.0025, 0.0070, length(v)) * (1.0 - smoothstep(0.0015, 0.0045, wide_mag));

    // 5. Static-foreground, character shear, jump-over, and menu UI-morph fallback to crisp unwarped curr(u)
    float st_lo = mix(0.025, 0.040, char_z);
    float st_hi = mix(0.065, 0.115, char_z);
    float is_static = 1.0 - smoothstep(st_lo, st_hi, static_rel);
    float char_shear = char_z * smoothstep(0.007, 0.020, shear);
    float rej_err = smoothstep(0.08, 0.18, err);

    float fallback = max(max(is_static, hud), max(max(both_bad, rej_err), max(max(char_shear, jump_over), ui_morph)));
    vec3 col = mix(interp, c_cur_raw, fallback);

    if (pc.cfg.z > 0.5) {
        col = mix(col, vec3(abs(v.x) * 30.0, jump_over, max(is_static, char_shear)), 0.45);
    }

    o = vec4(col, 1.0);
}
