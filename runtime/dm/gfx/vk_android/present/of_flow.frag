#version 450
// Built-in 2x Optical Flow FG v6 — Pass 3: Winner-take-all RGB+Luma midpoint optical flow + Anchored Jump-Over Guard.
// Key v6 fix: pure midpoint SAD |prev(u-0.5v) - curr(u+0.5v)| can "jump over" thin foreground objects (like the
// Tarnished's 15-px legs or weapon shaft) during a 30-px camera pan, matching stone-to-stone on both sides of the leg.
// Adding min(|curr(u) - prev(u-v)|, |prev(u) - curr(u+v)|) keeps leading/trailing edges of panning objects cheap while
// immediately rejecting any background vector trying to jump over the Tarnished's legs!
layout(set = 0, binding = 0) uniform sampler2D prev_pyr;
layout(set = 0, binding = 1) uniform sampler2D curr_pyr;
layout(set = 0, binding = 2) uniform sampler2D coarse_flow;

layout(push_constant) uniform P {
    vec4 inv_size; // (1/w, 1/h, has_coarse, search_radius)
    vec4 params;   // (max_mv_u, max_mv_v, 0, 0)
} pc;

layout(location = 0) out vec4 o;

float rgba_err(vec4 a, vec4 b) {
    vec4 d = abs(a - b);
    return (d.r + d.g + d.b) * 0.22 + d.a * 0.34;
}

// 9-tap 3x3 RGB + Luma midpoint SAD + 2-tap anchored foreground jump-over guard
float patch_sad(vec2 u, vec2 v, vec2 px, vec4 p_u, vec4 c_u) {
    vec2 u0 = u - 0.5 * v;
    vec2 u1 = u + 0.5 * v;
    float s = 0.0;
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            vec2 off = vec2(float(i), float(j)) * px;
            vec4 p0 = texture(prev_pyr, u0 + off);
            vec4 p1 = texture(curr_pyr, u1 + off);
            float w = (i == 0 && j == 0) ? 2.0 : 1.0;
            s += rgba_err(p0, p1) * w;
        }
    }
    vec2 oob0 = max(vec2(0.0) - u0, max(u0 - vec2(1.0), vec2(0.0)));
    vec2 oob1 = max(vec2(0.0) - u1, max(u1 - vec2(1.0), vec2(0.0)));
    s += (oob0.x + oob0.y + oob1.x + oob1.y) * 16.0;
    float mid_err = s * (1.0 / 10.0);

    // Anchored jump-over penalty: at least one of prev(u-v)==curr(u) or curr(u+v)==prev(u) must hold!
    // Passes on panning object interiors AND leading/trailing edges; rejects background vectors jumping over thin legs.
    vec2 ub = u - v;
    vec2 uf = u + v;
    bool in_b = (ub.x >= 0.0 && ub.x <= 1.0 && ub.y >= 0.0 && ub.y <= 1.0);
    bool in_f = (uf.x >= 0.0 && uf.x <= 1.0 && uf.y >= 0.0 && uf.y <= 1.0);
    float anc = 0.0;
    if (in_b && in_f) {
        anc = min(rgba_err(c_u, texture(prev_pyr, ub)), rgba_err(p_u, texture(curr_pyr, uf)));
    } else if (in_b) {
        anc = rgba_err(c_u, texture(prev_pyr, ub));
    } else if (in_f) {
        anc = rgba_err(p_u, texture(curr_pyr, uf));
    }

    return mid_err + anc * 0.55;
}

void main() {
    vec2 px = pc.inv_size.xy;
    vec2 u = gl_FragCoord.xy * px;

    vec4 p_u = texture(prev_pyr, u);
    vec4 c_u = texture(curr_pyr, u);
    vec4 c_dx = abs(c_u - texture(curr_pyr, u + vec2(px.x, 0.0)));
    vec4 c_dy = abs(c_u - texture(curr_pyr, u + vec2(0.0, px.y)));
    float contrast = max(c_dx.a + (c_dx.r + c_dx.g + c_dx.b) * 0.25,
                         c_dy.a + (c_dy.r + c_dy.g + c_dy.b) * 0.25);

    // 1. Winner-take-all candidate selection (zero motion vs center & 4 cardinal coarse parents)
    float zero_cost = patch_sad(u, vec2(0.0), px, p_u, c_u);
    vec2 best_v = vec2(0.0);
    float best_cost = zero_cost;

    if (pc.inv_size.z > 0.5) {
        vec2 cands[5];
        cands[0] = texture(coarse_flow, u).xy;
        cands[1] = texture(coarse_flow, u + vec2( px.x * 2.0, 0.0)).xy;
        cands[2] = texture(coarse_flow, u + vec2(-px.x * 2.0, 0.0)).xy;
        cands[3] = texture(coarse_flow, u + vec2(0.0,  px.y * 2.0)).xy;
        cands[4] = texture(coarse_flow, u + vec2(0.0, -px.y * 2.0)).xy;
        for (int k = 0; k < 5; k++) {
            vec2 cv = cands[k];
            float bias = (contrast < 0.018) ? ((k == 0) ? -0.002 : 0.001) : ((k == 0) ? 0.003 : 0.006);
            float cost = patch_sad(u, cv, px, p_u, c_u) + bias;
            if (cost < best_cost) {
                best_cost = cost;
                best_v = cv;
            }
        }
    }

    // 2. Local 1-texel refinement around the winning seed
    vec2 seed_v = best_v;
    int rad = int(pc.inv_size.w + 0.5);
    for (int dy = -rad; dy <= rad; dy++) {
        for (int dx = -rad; dx <= rad; dx++) {
            if (dx == 0 && dy == 0) continue;
            vec2 cand = seed_v + vec2(float(dx), float(dy)) * px;
            float reg = (abs(float(dx)) + abs(float(dy))) * 0.0025 + length(cand) * 0.03;
            float cost = patch_sad(u, cand, px, p_u, c_u) + reg;
            if (cost < best_cost) {
                best_cost = cost;
                best_v = cand;
            }
        }
    }

    // 3. Parabolic sub-pixel refinement at +/- 0.5 texel
    vec2 half_step = px * 0.5;
    float c_c = patch_sad(u, best_v, px, p_u, c_u);
    float c_l = patch_sad(u, best_v - vec2(half_step.x, 0.0), px, p_u, c_u);
    float c_r = patch_sad(u, best_v + vec2(half_step.x, 0.0), px, p_u, c_u);
    float c_u_c = patch_sad(u, best_v - vec2(0.0, half_step.y), px, p_u, c_u);
    float c_d = patch_sad(u, best_v + vec2(0.0, half_step.y), px, p_u, c_u);
    float denom_x = (c_l + c_r - 2.0 * c_c);
    float denom_y = (c_u_c + c_d - 2.0 * c_c);
    vec2 sub = vec2(0.0);
    if (denom_x > 1e-4) sub.x = clamp(0.5 * (c_l - c_r) / denom_x, -0.5, 0.5);
    if (denom_y > 1e-4) sub.y = clamp(0.5 * (c_u_c - c_d) / denom_y, -0.5, 0.5);
    best_v += sub * half_step;

    best_v = clamp(best_v, -pc.params.xy, pc.params.xy);

    // 4. Relative zero-motion lock on textured static objects
    float final_err = patch_sad(u, best_v, px, p_u, c_u);
    if (contrast >= 0.018) {
        if (final_err >= zero_cost * 0.68 - 0.005 || length(best_v / px) < 0.25) {
            best_v = vec2(0.0);
            final_err = zero_cost;
        }
    } else if (final_err > zero_cost + 0.008) {
        best_v = vec2(0.0);
        final_err = zero_cost;
    }

    o = vec4(best_v, final_err, contrast);
}
