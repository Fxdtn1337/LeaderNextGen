#version 330

uniform sampler2D SceneDepth;
layout(std140) uniform TargetLight {
    mat4 InvViewProjection;
    vec4 CenterStrength;
    vec4 DepthRange; // depth scale, bias, inverse light radius squared, padding
};
in vec2 texCoord;
out vec4 fragColor;

void main() {
    float depth = texture(SceneDepth, texCoord).r;
    if (depth <= 0.0) discard;
    float z = depth * DepthRange.x + DepthRange.y;
    vec4 world = InvViewProjection * vec4(texCoord * 2.0 - 1.0, z, 1.0);
    if (world.w <= 0.00001) discard;
    vec3 delta = world.xyz / world.w - CenterStrength.xyz;
    float d2 = dot(delta, delta);
    float attenuation = max(0.0, 1.0 - d2 * DepthRange.z);
    // Keep the target's own texture legible at the center of the glow.
    float light = attenuation * attenuation * mix(0.26, 1.0, smoothstep(0.10, 0.80, d2));
    fragColor = vec4(vec3(0.075, 0.89, 0.63) * light * CenterStrength.w, 0.0);
}
