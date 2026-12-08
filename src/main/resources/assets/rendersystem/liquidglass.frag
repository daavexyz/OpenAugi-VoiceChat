#version 120

uniform vec2 size;
uniform float radius;
uniform vec4 tint;
uniform bool frosted;
uniform sampler2D backdrop;
uniform vec2 backdropSize;

void main() {
    vec2 uv = gl_TexCoord[0].xy;
    vec2 point = (uv - 0.5) * size;
    vec2 corner = abs(point) - (size * 0.5 - radius);
    float distanceToEdge = length(max(corner, 0.0)) + min(max(corner.x, corner.y), 0.0) - radius;
    float antialias = max(fwidth(distanceToEdge), 0.6);
    float coverage = 1.0 - smoothstep(-antialias, 0.0, distanceToEdge);
    float edge = 1.0 - smoothstep(0.0, 1.3, -distanceToEdge);
    float bevel = 1.0 - smoothstep(0.0, min(9.0, size.y * 0.45), -distanceToEdge);
    float light = clamp(1.0 - uv.y - uv.x * 0.28, 0.0, 1.0);
    vec3 gleam = vec3(0.65, 0.87, 1.0);
    float shine = edge * (0.18 + 0.41 * light) + bevel * (0.045 + 0.065 * light);
    vec3 color = tint.rgb + gleam * (0.045 * (1.0 - uv.y));
    float opacity = tint.a;

    if (frosted) {
        vec2 pixel = 1.0 / backdropSize;
        vec2 offset = normalize(vec2(point.x, -point.y) + vec2(0.001)) * bevel * 9.0;
        vec2 sampleAt = (gl_FragCoord.xy - offset) * pixel;
        vec2 horizontal = vec2(4.0, 0.0) * pixel;
        vec2 vertical = vec2(0.0, 4.0) * pixel;
        vec3 scene = texture2D(backdrop, sampleAt).rgb * 0.24;
        scene += texture2D(backdrop, sampleAt + horizontal).rgb * 0.12;
        scene += texture2D(backdrop, sampleAt - horizontal).rgb * 0.12;
        scene += texture2D(backdrop, sampleAt + vertical).rgb * 0.12;
        scene += texture2D(backdrop, sampleAt - vertical).rgb * 0.12;
        scene += texture2D(backdrop, sampleAt + horizontal + vertical).rgb * 0.07;
        scene += texture2D(backdrop, sampleAt - horizontal - vertical).rgb * 0.07;
        scene += texture2D(backdrop, sampleAt - horizontal + vertical).rgb * 0.07;
        scene += texture2D(backdrop, sampleAt + horizontal - vertical).rgb * 0.07;
        color = mix(scene, color, opacity);
        opacity = 1.0;
    }

    gl_FragColor = vec4(mix(color, gleam, shine), max(opacity, shine) * coverage);
}
