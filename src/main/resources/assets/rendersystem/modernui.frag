#version 120

// Flat rounded surface for the Modern design: anti-aliased fill, optional hairline border,
// optional soft shadow (feather > 0) and optional blurred backdrop (frosted).

uniform vec2 size;
uniform float radius;
uniform vec4 tint;
uniform vec4 border;
uniform float borderWidth;
uniform float feather;
uniform bool frosted;
uniform float blur;
uniform sampler2D backdrop;
uniform vec2 backdropSize;

float roundedBox(vec2 point, vec2 halfSize, float cornerRadius) {
    vec2 corner = abs(point) - (halfSize - cornerRadius);
    return length(max(corner, 0.0)) + min(max(corner.x, corner.y), 0.0) - cornerRadius;
}

vec3 blurredScene() {
    vec2 pixel = 1.0 / backdropSize;
    vec2 center = gl_FragCoord.xy * pixel;
    vec3 scene = texture2D(backdrop, center).rgb * 0.12;
    float total = 0.12;
    for (int ring = 1; ring <= 3; ring++) {
        float reach = blur * float(ring);
        float weight = 0.12 / float(ring);
        for (int tap = 0; tap < 8; tap++) {
            float angle = float(tap) * 0.785398 + float(ring) * 0.392699;
            vec2 offset = vec2(cos(angle), sin(angle)) * reach * pixel;
            scene += texture2D(backdrop, center + offset).rgb * weight;
            total += weight;
        }
    }
    return scene / total;
}

void main() {
    vec2 point = (gl_TexCoord[0].xy - 0.5) * size;
    float distanceToEdge = roundedBox(point, size * 0.5, radius);
    float pixelSize = max(fwidth(distanceToEdge), 0.0001);

    if (feather > 0.0) {
        float shadow = 1.0 - smoothstep(-feather, 0.0, distanceToEdge);
        gl_FragColor = vec4(tint.rgb, tint.a * shadow * shadow);
        return;
    }

    float coverage = clamp(0.5 - distanceToEdge / pixelSize, 0.0, 1.0);
    vec3 color = tint.rgb;
    float opacity = tint.a;
    if (frosted) {
        color = mix(blurredScene(), tint.rgb, tint.a);
        opacity = 1.0;
    }

    if (borderWidth > 0.0 && border.a > 0.0) {
        float inner = clamp(0.5 - (distanceToEdge + borderWidth * pixelSize) / pixelSize, 0.0, 1.0);
        float rim = 1.0 - inner;
        float edgeOpacity = border.a * rim;
        color = mix(color, border.rgb, edgeOpacity / max(edgeOpacity + opacity * (1.0 - edgeOpacity), 0.0001));
        opacity = edgeOpacity + opacity * (1.0 - edgeOpacity);
    }

    gl_FragColor = vec4(color, opacity * coverage);
}
