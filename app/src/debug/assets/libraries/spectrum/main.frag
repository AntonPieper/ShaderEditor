#version 300 es
precision highp float;
precision highp int;

/// The library's example: the notes as bars, low to high, warm on a beat.
/// The grey line is 440 hertz.
#include "spectrum.glsl"

uniform vec2 resolution;
out vec4 color;

void main() {
	vec2 uv = gl_FragCoord.xy / resolution;
	vec4 now = beatNow();
	float bar = step(uv.y, shown(noteAt(uv.x).g, now, 40.0));
	float line = step(abs(uv.x - placeOf(440.0)), 1.0 / resolution.x);
	vec3 tint = mix(vec3(0.0, 0.5, 1.0), vec3(1.0, 0.6, 0.2), now.g);
	color = vec4(tint * bar + 0.3 * line, 1.0);
}
