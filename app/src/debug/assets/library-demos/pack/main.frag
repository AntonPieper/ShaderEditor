#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// One wave, kept in a picture of 8 bit numbers, seen very close. Above, in one
// channel: it moves in steps. Below, packed into two: it is smooth.
#include <pack/pack.glsl>
uniform vec2 resolution;
uniform float time;

// As a channel of a picture keeps it.
float kept(float x) {
	return floor(x * 255.0 + 0.5) / 255.0;
}

float wave(float x) {
	return 0.5 + 0.012 * sin(7.0 * x - 1.5 * time);
}

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	bool above = uv.y > 0.5;
	float v = wave(uv.x);
	vec2 two = pack(v);
	float seen = above ? kept(v) : unpack(vec2(kept(two.x), kept(two.y)));
	float y = (fract(2.0 * uv.y) - 0.5) / 30.0 + 0.5;
	float line = clamp(1.5 - abs(y - seen) * 15.0 * resolution.y * 0.6, 0.0, 1.0);
	vec3 ink = above ? vec3(1.0, 0.55, 0.25) : vec3(0.4, 0.95, 0.75);
	vec3 color = mix(vec3(0.08, 0.09, 0.12), ink, 0.25 * step(y, seen));
	color = mix(color, ink, line);
	gl_FragColor = vec4(mix(color, vec3(0.4), step(abs(uv.y - 0.5) * resolution.y, 1.0)), 1.0);
}
