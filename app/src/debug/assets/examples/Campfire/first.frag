#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The first fire, drawn at the start and when the screen turns: a few
// tongues, which fire.frag takes up from here.
#include "../lib/noise.glsl"

uniform vec2 resolution; // size of this pass's picture in pixels

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - resolution * vec2(0.5, 0.27)) / unit;
	p.x += 0.10 * p.y * sin(p.y * 16.0);
	float top = 0.42 * (1.0 - smoothstep(0.0, 0.13, abs(p.x))) * (0.5 + 0.8 * valueNoise(vec2(p.x * 26.0, 2.0)));
	float heat = p.y < -0.02 || top < 0.01 ? 0.0 : clamp(1.0 - p.y / max(top, 0.01), 0.0, 1.0);
	gl_FragColor = vec4(heat, 0.0, 0.0, 1.0);
}
