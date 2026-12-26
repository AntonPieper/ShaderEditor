#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// Sand that falls, piles up and runs to the side the phone is tilted to.
///
/// Draw with a finger to pour more. `fall.frag` moves the grains, eight
/// steps a frame; this file draws them. Change the colours, or Adjust.
///
/// #sand #particles #physics #game

#pragma se input "fall.frag"
uniform sampler2D grains;

#include <noise/noise.glsl>

uniform vec2 resolution; // size of the screen in pixels

#pragma se control "Background"
const vec3 AIR = vec3(0.93, 0.89, 0.82);

vec3 colour(float i) {
	return i < 1.0 ? vec3(0.16, 0.25, 0.33) // slate
		: i < 2.0 ? vec3(0.33, 0.49, 0.51) // sage
		: i < 3.0 ? vec3(0.91, 0.71, 0.44) // ochre
		: i < 4.0 ? vec3(0.85, 0.44, 0.29) // terracotta
		: vec3(0.58, 0.22, 0.24); // brick
}

void main(void) {
	// GLSL ES 1.00 cannot ask a texture for its size: 0.2 is the scale
	// of the passes, cut to whole cells as the app does.
	vec2 cells = floor(resolution * 0.2 + 0.001);
	vec2 cell = floor(gl_FragCoord.xy / resolution * cells);
	vec4 here = texture2D(grains, (cell + 0.5) / cells);

	// How much sand lies over this cell, towards the light at the upper
	// left: a grain at the top is bright, one below lies in shade, and
	// in the air it makes a soft shadow.
	float over = 0.0;
	for (int i = 1; i <= 8; ++i) {
		vec2 to = cell + floor(vec2(-0.5, 1.0) * float(i) + 0.5);
		over += step(0.75, texture2D(grains, (to + 0.5) / cells).r) / 8.0;
	}
	vec3 air = AIR * (1.0 - 0.12 * over) * (0.94 + 0.06 * gl_FragCoord.y / resolution.y);
	vec3 sand = colour(floor(5.0 * here.g)) * (0.86 + 0.28 * here.b) * (1.18 - 0.26 * over);
	vec3 color = mix(air, sand, step(0.75, here.r));
	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0;
	gl_FragColor = vec4(color, 1.0);
}
