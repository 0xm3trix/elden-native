#version 450
// Built-in 2x Optical Flow FG v4 — Pass 4: 3x3 exact vector median + discontinuity map.
// Destroys outlier blocks while preserving sharp object boundaries (Tarnished/scythe/trees).
layout(set = 0, binding = 0) uniform sampler2D flow_tex;
layout(set = 0, binding = 1) uniform sampler2D pyr_tex;

layout(push_constant) uniform P {
    vec4 inv_size; // (1/w, 1/h, 0, 0)
} pc;

layout(location = 0) out vec4 o;

#define S2(a, b) { float _t = min(a, b); b = max(a, b); a = _t; }

float median9(float v[9]) {
    S2(v[1], v[2]); S2(v[4], v[5]); S2(v[7], v[8]);
    S2(v[0], v[1]); S2(v[3], v[4]); S2(v[6], v[7]);
    S2(v[1], v[2]); S2(v[4], v[5]); S2(v[7], v[8]);
    S2(v[0], v[3]); S2(v[5], v[8]); S2(v[4], v[7]);
    S2(v[3], v[6]); S2(v[1], v[4]); S2(v[2], v[5]);
    S2(v[4], v[7]); S2(v[4], v[2]); S2(v[6], v[4]);
    S2(v[4], v[2]);
    return v[4];
}

void main() {
    vec2 px = pc.inv_size.xy;
    vec2 u = gl_FragCoord.xy * px;

    float vx[9], vy[9], er[9];
    vec2 raw[9];
    int idx = 0;
    for (int dy = -1; dy <= 1; dy++) {
        for (int dx = -1; dx <= 1; dx++) {
            vec4 f = texture(flow_tex, u + vec2(float(dx), float(dy)) * px);
            raw[idx] = f.xy;
            vx[idx] = f.x;
            vy[idx] = f.y;
            er[idx] = f.z;
            idx++;
        }
    }

    vec2 med = vec2(median9(vx), median9(vy));
    float med_err = median9(er);

    float max_dev = 0.0;
    for (int k = 0; k < 9; k++) max_dev = max(max_dev, length(raw[k] - med));

    o = vec4(med, med_err, max_dev);
}
