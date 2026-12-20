#version 300 es
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The measurement: the mean colour of a round patch in the middle of the
// view, kept in three pixels, red, green and blue. A camera's picture
// trembles, so each frame goes only a part of the way to the new value,
// and the digits stand still. GLSL ES 3.00 for textureSize.
#pragma se target size=3x1
#pragma se input "view.frag" filter=linear
uniform sampler2D view;
#pragma se input "meter.frag" frame=previous
uniform sampler2D before;

#include "../lib/pack.glsl"

const float PATCH = 0.02; // radius of the patch, in short sides of the screen
const float SETTLE = 0.15; // seconds; more is calmer and slower

uniform int frame; // frames drawn since load
uniform float timeDelta; // seconds the frame before took

out vec4 fragColor;

void main(void) {
	vec2 size = vec2(textureSize(view, 0));
	vec2 patch_ = PATCH * min(size.x, size.y) / size;
	vec3 sum = vec3(0.0);
	for (int i = 0; i < 32; ++i) {
		// Points on a spiral whose turns lie equally dense.
		float a = 2.39996 * float(i);
		sum += texture(view, 0.5 + patch_ * sqrt((float(i) + 0.5) / 32.0) * vec2(cos(a), sin(a))).rgb;
	}
	float x = gl_FragCoord.x; // 0.5 red, 1.5 green, 2.5 blue
	float now = (x < 1.0 ? sum.r : x < 2.0 ? sum.g : sum.b) / 32.0;
	float mean = unpack(texture(before, vec2(x / 3.0, 0.5)).rg);
	float share = frame < 2 ? 1.0 : 1.0 - exp(-timeDelta / SETTLE);
	fragColor = vec4(pack(mix(mean, now, share)), 0.0, 1.0);
}
