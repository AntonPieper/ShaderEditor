#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The night behind the firs: a glow low in the sky, and two ridges of
// forest lost in the haze. Soft, so a quarter of the size will do.
#pragma se target scale=0.25 fps=1

#include "../lib/noise.glsl"

uniform vec2 resolution; // size of this pass's picture in pixels

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	float unit = min(resolution.x, resolution.y);
	vec2 p = gl_FragCoord.xy / unit;
	vec3 color = mix(vec3(0.105, 0.145, 0.215), vec3(0.018, 0.026, 0.055), smoothstep(0.15, 0.95, uv.y));
	vec2 d = (uv - vec2(0.60, 0.40)) * vec2(1.0, 1.5);
	color += vec3(0.10, 0.12, 0.14) * exp(-5.0 * dot(d, d));
	for (int i = 0; i < 2; ++i) {
		float k = float(i);
		float x = p.x * (34.0 - 12.0 * k) + 50.0 * k;
		float peak = 1.0 - 2.0 * abs(fract(x) - 0.5);
		float top = 0.40 - 0.08 * k + 0.025 * sin(3.0 * p.x + 2.0 * k) + (0.012 + 0.03 * hash21(vec2(floor(x), k))) * peak;
		color = mix(color, mix(vec3(0.115, 0.155, 0.22), vec3(0.075, 0.108, 0.160), k), smoothstep(-0.004, 0.004, top - uv.y));
	}
	gl_FragColor = vec4(color, 1.0);
}
