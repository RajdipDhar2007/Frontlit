package com.rajdipdhar.frontlit.gl

object Shaders {
    /** A quad covering the target. `uv` is 0..1 with the origin at the first row in memory. */
    const val QUAD = """#version 300 es
out vec2 uv;
void main() {
    uv = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1));
    gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
}"""

    /** Copies a camera or decoder frame into an ordinary upright texture. */
    const val COPY_EXTERNAL = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
in vec2 uv;
out vec4 color;
uniform samplerExternalOES source;
uniform mat4 matrix;
void main() { color = vec4(texture(source, (matrix * vec4(uv, 0.0, 1.0)).xy).rgb, 1.0); }"""

    /** Shrinks a picture and keeps only its highlights, in linear light. */
    const val HIGHLIGHTS = """#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D source;
uniform vec2 texel;
void main() {
    vec3 c = texture(source, uv + texel * vec2(-1.0, -1.0)).rgb + texture(source, uv + texel * vec2(1.0, -1.0)).rgb
           + texture(source, uv + texel * vec2(-1.0, 1.0)).rgb + texture(source, uv + texel * vec2(1.0, 1.0)).rgb;
    c *= 0.25;
    c *= c;
    float peak = max(c.r, max(c.g, c.b));
    color = vec4(c * smoothstep(0.45, 0.95, peak), 1.0);
}"""

    const val BLUR = """#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D source;
uniform vec2 step_;
void main() {
    vec3 c = texture(source, uv).rgb * 0.1964826;
    c += (texture(source, uv + step_ * 1.4117647).rgb + texture(source, uv - step_ * 1.4117647).rgb) * 0.2969069;
    c += (texture(source, uv + step_ * 3.2941176).rgb + texture(source, uv - step_ * 3.2941176).rgb) * 0.0944704;
    c += (texture(source, uv + step_ * 5.1764706).rgb + texture(source, uv - step_ * 5.1764706).rgb) * 0.0103814;
    color = vec4(c, 1.0);
}"""

    /**
     * Develops a frame. `region` is the part of the whole photo this draw covers and `crop` the part
     * of the source it reads, so a large photo can be done in tiles with no visible seams.
     */
    const val FILM = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler3D;
in vec2 uv;
out vec4 color;
uniform sampler2D source;
uniform sampler2D glow;
uniform sampler3D lut;
uniform mat4 crop;
uniform mat4 glowCrop;
uniform vec4 region;
uniform float aspect;
uniform float amount;
uniform float gain;
uniform float grain;
uniform float halation;
uniform float bloom;
uniform float vignette;
uniform float seed;
uniform vec2 cornerSize;
uniform float cornerRadius;

const float LUT_SIZE = 33.0;

uint hash(uvec3 v) {
    v = v * 1664525u + 1013904223u;
    v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
    v ^= v >> 16u;
    v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
    return v.x ^ v.z;
}

float cell(ivec2 p, uint layer) {
    return float(hash(uvec3(uvec2(p + 32768), layer)) >> 8u) / 16777215.0 * 2.0 - 1.0;
}

float noise(vec2 p, uint layer) {
    ivec2 i = ivec2(floor(p));
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(cell(i, layer), cell(i + ivec2(1, 0), layer), f.x),
               mix(cell(i + ivec2(0, 1), layer), cell(i + ivec2(1, 1), layer), f.x), f.y);
}

void main() {
    vec3 original = texture(source, (crop * vec4(uv, 0.0, 1.0)).xy).rgb;
    // Brightens or darkens without moving black or white.
    vec3 linear = original * original;
    original = sqrt(linear * gain / (1.0 + (gain - 1.0) * linear));
    vec2 place = region.xy + uv * region.zw;
    vec3 c = original;

    if (amount > 0.0) {
        // Light spreads inside the film before the dyes form, so glow is added ahead of the table.
        if (halation + bloom > 0.0) {
            vec3 spread = texture(glow, (glowCrop * vec4(place, 0.0, 1.0)).xy).rgb;
            float bright = dot(spread, vec3(0.3, 0.5, 0.2));
            vec3 light = c * c;
            vec3 add = spread * bloom * 0.55 + vec3(1.0, 0.26, 0.07) * bright * halation * 0.75 * (1.0 - 0.7 * light);
            c = sqrt(light + add * (1.0 - light * 0.6));
        }
        c = texture(lut, clamp(c, 0.0, 1.0) * ((LUT_SIZE - 1.0) / LUT_SIZE) + 0.5 / LUT_SIZE).rgb;

        vec2 fromCenter = (place - 0.5) * vec2(min(aspect, 1.0), min(1.0 / aspect, 1.0)) * 2.0;
        c *= 1.0 - vignette * smoothstep(0.25, 1.9, dot(fromCenter, fromCenter));

        if (grain > 0.0) {
            // Grain is sized against the picture, so preview and full-size photo match.
            vec2 p = place * vec2(min(aspect, 1.0), min(1.0 / aspect, 1.0)) * 1000.0;
            uint s = uint(seed);
            float fine = noise(p, s) * 0.75 + noise(p * 0.47 + 17.0, s + 1u) * 0.6;
            vec3 dye = vec3(noise(p * 0.9 + 5.0, s + 2u), noise(p * 0.9 + 9.0, s + 3u), noise(p * 0.9 + 13.0, s + 4u));
            float l = dot(c, vec3(0.299, 0.587, 0.114));
            // Densest in the mid-tones, and nearly absent in clear highlights and solid black.
            float strength = grain * 0.115 * (0.18 + 0.82 * pow(max(4.0 * l * (1.0 - l), 0.0), 0.8));
            c += (vec3(fine) + dye * 0.22 * step(0.004, abs(c.r - c.b))) * strength;
        }
        c = mix(original, c, amount);
    }

    // Half a code value of noise hides banding when the result is stored in 8 bits.
    c += cell(ivec2(place * 8192.0), uint(seed) + 9u) * (0.5 / 255.0) * step(0.001, amount);

    if (cornerRadius > 0.0) {
        vec2 q = abs(uv - 0.5) * cornerSize - cornerSize * 0.5 + cornerRadius;
        float outside = length(max(q, 0.0)) - cornerRadius;
        c = mix(c, vec3(0.0), clamp(outside + 0.5, 0.0, 1.0));
    }
    color = vec4(clamp(c, 0.0, 1.0), 1.0);
}"""

    /** One step of the brightness pyramid used for motion search. */
    const val SHRINK = """#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D source;
uniform vec2 texel;
void main() {
    vec3 c = vec3(0.0);
    for (int y = 0; y < 2; y++) for (int x = 0; x < 2; x++)
        c += texture(source, uv + texel * (vec2(float(x), float(y)) * 2.0 - 1.0)).rgb;
    color = vec4(c * 0.25, 1.0);
}"""

    /**
     * Finds where each block moved. It searches for the vector that makes the earlier frame, moved
     * forward, match the later frame, moved back, at the exact moment being drawn; that leaves no
     * holes to fill. Motion is in units of the whole picture.
     */
    const val MOTION = """#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D earlier;
uniform sampler2D later;
uniform sampler2D coarse;
uniform vec2 texel;
uniform vec2 coarseTexel;
uniform float hasCoarse;
uniform float blend;
uniform int reach;

float mismatch(vec2 v) {
    vec2 a = uv - v * blend;
    vec2 b = uv + v * (1.0 - blend);
    float sum = 0.0;
    for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
        vec2 o = vec2(float(x), float(y)) * texel;
        vec3 d = abs(texture(earlier, a + o).rgb - texture(later, b + o).rgb);
        sum += d.r + d.g + d.b;
    }
    return sum;
}

void main() {
    vec2 best = vec2(0.0);
    float bestCost = mismatch(best);
    if (hasCoarse > 0.5) {
        for (int i = 0; i < 5; i++) {
            vec2 o = i == 0 ? vec2(0.0) : i == 1 ? vec2(1.0, 0.0) : i == 2 ? vec2(-1.0, 0.0) : i == 3 ? vec2(0.0, 1.0) : vec2(0.0, -1.0);
            vec2 v = texture(coarse, uv + o * coarseTexel).xy;
            float cost = mismatch(v) + (i == 0 ? 0.0 : 0.02);
            if (cost < bestCost) { bestCost = cost; best = v; }
        }
    }
    vec2 start = best;
    for (int y = -reach; y <= reach; y++) for (int x = -reach; x <= reach; x++) {
        if (x == 0 && y == 0) continue;
        vec2 v = start + vec2(float(x), float(y)) * texel;
        // A small price per step keeps flat areas still instead of letting them wander.
        float cost = mismatch(v) + 0.03 * length(vec2(float(x), float(y)));
        if (cost < bestCost) { bestCost = cost; best = v; }
    }
    // Refine between steps by fitting a parabola through the neighbours.
    float l = mismatch(best - vec2(texel.x, 0.0)), r = mismatch(best + vec2(texel.x, 0.0));
    float d = mismatch(best - vec2(0.0, texel.y)), t = mismatch(best + vec2(0.0, texel.y));
    float m = mismatch(best);
    vec2 bend = vec2(l + r - 2.0 * m, d + t - 2.0 * m);
    vec2 offset = vec2(bend.x > 0.01 ? (l - r) / (2.0 * bend.x) : 0.0, bend.y > 0.01 ? (d - t) / (2.0 * bend.y) : 0.0);
    color = vec4(best + clamp(offset, -0.5, 0.5) * texel, 0.0, 1.0);
}"""

    /** Replaces each vector with the one its neighbours agree on most, removing strays. */
    const val SETTLE = """#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D source;
uniform vec2 texel;
void main() {
    vec2 v[9];
    int n = 0;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++)
        v[n++] = texture(source, uv + vec2(float(x), float(y)) * texel).xy;
    vec2 best = v[4];
    float bestSum = 1e9;
    for (int i = 0; i < 9; i++) {
        float sum = 0.0;
        for (int j = 0; j < 9; j++) sum += distance(v[i], v[j]);
        if (sum < bestSum) { bestSum = sum; best = v[i]; }
    }
    color = vec4(best, 0.0, 1.0);
}"""

    /** Draws the in-between frame, falling back to a plain dissolve where the motion was not found. */
    const val COMPOSE = """#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D earlier;
uniform sampler2D later;
uniform sampler2D motion;
uniform float blend;
void main() {
    vec2 v = texture(motion, uv).xy;
    vec3 a = texture(earlier, uv - v * blend).rgb;
    vec3 b = texture(later, uv + v * (1.0 - blend)).rgb;
    vec3 moved = mix(a, b, blend);
    vec3 plain = mix(texture(earlier, uv).rgb, texture(later, uv).rgb, blend);
    vec3 d = abs(a - b);
    float trust = 1.0 - smoothstep(0.18, 0.45, max(d.r, max(d.g, d.b)));
    color = vec4(mix(plain, moved, trust), 1.0);
}"""
}
