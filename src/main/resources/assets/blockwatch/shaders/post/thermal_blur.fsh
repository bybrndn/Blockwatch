#version 330
#extension GL_ARB_separate_shader_objects : require

// Thermal Module: softens the warm-body silhouettes (their alpha), so bodies are hottest at the core.

uniform sampler2D InSampler;

layout(std140) uniform ThermalBlur {
    vec2 BlurDir;
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    float sum = 0.0;
    float total = 0.0;
    for (int i = -6; i <= 6; i++) {
        float weight = 7.0 - abs(float(i));
        sum += texture(InSampler, texCoord + BlurDir * float(i)).a * weight;
        total += weight;
    }
    fragColor = vec4(0.0, 0.0, 0.0, sum / total);
}
