#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// One number in two 8 bit channels: below, read back from the first
// channel alone, it moves in steps; from both, it does not.
#include <pack/pack.glsl>
uniform vec2 resolution;
uniform float time;

float kept(float x) {
	return floor(x * 255.0 + 0.5) / 255.0;
}

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	// A slow ramp, magnified, so that the steps of 8 bits can be seen.
	float v = 0.4 + 0.02 * uv.x + 0.004 * sin(time);
	vec2 two = vec2(kept(pack(v).x), kept(pack(v).y));
	float seen = uv.y < 0.5 ? unpack(two) : kept(v);
	gl_FragColor = vec4(vec3(fract(seen * 100.0)) * step(0.01, abs(uv.y - 0.5)), 1.0);
}
