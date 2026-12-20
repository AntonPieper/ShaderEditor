#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The first smoke: a thread that has been rising for a while, so the
// first picture is not empty.
#include "../lib/pack.glsl"
#include "stick.glsl"

uniform vec2 resolution; // size of this picture in pixels

void main(void) {
	vec2 p = (gl_FragCoord.xy - EMBER * resolution) / min(resolution.x, resolution.y);
	float y = max(p.y, 0.0);
	float x = p.x - 0.09 * y * sin(7.0 * y) - 0.03 * y * sin(17.0 * y + 1.0);
	float wide = 0.008 + 0.05 * y;
	float s = exp(-x * x / (wide * wide)) * step(0.0, p.y) * exp(-1.6 * y);
	gl_FragColor = vec4(pack(s), pack(0.0));
}
