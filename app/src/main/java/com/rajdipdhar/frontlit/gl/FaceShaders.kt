package com.rajdipdhar.frontlit.gl

/** Shaders for the face filters. Picture coordinates here run 0..1 with y up. */
object FaceShaders {
    const val COPY = """#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D source;
uniform mat4 matrix;
void main() { color = vec4(texture(source, (matrix * vec4(uv, 0.0, 1.0)).xy).rgb, 1.0); }"""

    /** Lays down the picture, swelling the places a filter wants larger. */
    const val BASE_VERTEX = """#version 300 es
out vec2 place;
uniform mat4 post;
void main() {
    place = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1));
    gl_Position = post * vec4(place * 2.0 - 1.0, 0.0, 1.0);
}"""

    const val BASE = """#version 300 es
precision highp float;
in vec2 place;
out vec4 color;
uniform sampler2D source;
uniform mat4 matrix;
uniform float aspect;
uniform int count;
uniform vec4 bulges[12];
void main() {
    vec2 p = place;
    // Undone in reverse, so that overlapping ones stay smooth.
    for (int i = 0; i < count; i++) {
        vec4 b = bulges[i];
        vec2 away = (p - b.xy) * vec2(aspect, 1.0);
        float d = dot(away, away) / (b.z * b.z);
        if (d < 1.0) { float fall = 1.0 - d; p -= (p - b.xy) * b.w * fall * fall; }
    }
    color = vec4(texture(source, (matrix * vec4(p, 0.0, 1.0)).xy).rgb, 1.0);
}"""

    /** A face mesh: where each point is shown, where it was photographed, and where it is on the face plane. */
    const val SKIN_VERTEX = """#version 300 es
layout(location = 0) in vec2 shown;
layout(location = 1) in vec2 taken;
layout(location = 2) in vec2 plane;
out vec2 at;
out vec2 face;
uniform mat4 post;
void main() {
    at = taken;
    face = plane;
    gl_Position = post * vec4(shown * 2.0 - 1.0, 0.0, 1.0);
}"""

    /** Evens out skin by averaging nearby pixels of a similar colour; edges and fine texture stay. */
    const val SOFTEN = """#version 300 es
precision highp float;
in vec2 at;
in vec2 face;
out vec4 color;
uniform sampler2D source;
uniform sampler2D mask;
uniform mat4 matrix;
uniform vec2 reach;
uniform float amount;
vec3 pick(vec2 p) { return texture(source, (matrix * vec4(p, 0.0, 1.0)).xy).rgb; }
void main() {
    float strength = texture(mask, face).a * amount;
    vec3 here = pick(at);
    vec3 sum = here;
    float weight = 1.0;
    for (int ring = 1; ring <= 3; ring++) for (int i = 0; i < 8; i++) {
        float a = (float(i) + float(ring) * 0.37) * 0.7853982;
        vec3 c = pick(at + vec2(cos(a), sin(a)) * reach * float(ring) / 3.0);
        vec3 d = c - here;
        float w = exp(-dot(d, d) * 90.0) * (1.25 - float(ring) * 0.25);
        sum += c * w;
        weight += w;
    }
    vec3 smooth_ = sum / weight;
    // A little of the original detail goes back in: skin without pores looks like plastic.
    vec3 result = mix(here, smooth_ + (here - smooth_) * 0.22, 1.0);
    result += (1.0 - result) * result * 0.10;
    color = vec4(result, 1.0) * strength;
}"""

    const val PAINT = """#version 300 es
precision highp float;
in vec2 at;
in vec2 face;
out vec4 color;
uniform sampler2D art;
uniform sampler2D source;
uniform mat4 matrix;
void main() {
    vec4 paint = texture(art, face);
    // Make-up takes on the light falling on the skin under it.
    vec3 skin = texture(source, (matrix * vec4(at, 0.0, 1.0)).xy).rgb;
    float light = clamp(dot(skin, vec3(0.3, 0.59, 0.11)) * 1.25 + 0.28, 0.35, 1.05);
    color = vec4(paint.rgb * light, paint.a);
}"""

    const val PROP_VERTEX = """#version 300 es
layout(location = 0) in vec3 position;
layout(location = 1) in vec2 where;
layout(location = 2) in float shade;
out vec2 at;
out float tone;
uniform mat4 view;
uniform mat4 post;
void main() {
    at = where;
    tone = shade;
    gl_Position = post * (view * vec4(position, 1.0));
}"""

    const val PROP = """#version 300 es
precision highp float;
in vec2 at;
in float tone;
out vec4 color;
uniform sampler2D art;
uniform float light;
uniform float alpha;
uniform float glows;
uniform float cutout;
void main() {
    vec4 c = texture(art, at) * alpha;
    if (c.a < cutout) discard;
    color = vec4(c.rgb * mix(light * tone, 1.0, glows), c.a * (1.0 - glows));
}"""
}
