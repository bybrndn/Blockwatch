#version 330
#extension GL_ARB_separate_shader_objects : require

// Thermal Module: the world turns cold and dark (from its brightness); warm bodies glow red, orange and yellow,
// hottest at the core, with a dim red halo. Bodies come from the entity-outline buffer, so they show through walls.

uniform sampler2D MainSampler;
uniform sampler2D GlowSampler;
uniform sampler2D BodySampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

vec3 heat(float t) {
    vec3 c0 = vec3(0.02, 0.03, 0.08);  // coldest: near-black navy
    vec3 c1 = vec3(0.11, 0.15, 0.30);  // cool slate blue
    vec3 c2 = vec3(0.55, 0.10, 0.05);  // deep red
    vec3 c3 = vec3(0.95, 0.42, 0.06);  // orange
    vec3 c4 = vec3(1.00, 0.72, 0.12);  // amber
    vec3 c5 = vec3(1.00, 0.95, 0.62);  // hottest: pale yellow
    if (t < 0.30) return mix(c0, c1, t / 0.30);
    if (t < 0.50) return mix(c1, c2, (t - 0.30) / 0.20);
    if (t < 0.70) return mix(c2, c3, (t - 0.50) / 0.20);
    if (t < 0.88) return mix(c3, c4, (t - 0.70) / 0.18);
    return mix(c4, c5, clamp((t - 0.88) / 0.12, 0.0, 1.0));
}

void main() {
    vec3 scene = texture(MainSampler, texCoord).rgb;
    float brightness = dot(scene, vec3(0.299, 0.587, 0.114));
    float glow = texture(GlowSampler, texCoord).a;
    float body = texture(BodySampler, texCoord).a;

    float t = brightness * 0.3;
    if (glow > 0.01) {
        t = max(t, 0.30 + 0.20 * smoothstep(0.0, 0.5, glow));
    }
    if (body > 0.5) {
        t = max(t, 0.62 + 0.38 * smoothstep(0.35, 1.0, glow));
    }
    fragColor = vec4(heat(t), 1.0);
}
