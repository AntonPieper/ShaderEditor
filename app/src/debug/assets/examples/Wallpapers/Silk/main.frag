#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// #cloth #calm

// Silk in slow motion. The folds are soft, so folds.frag works them out at an
// eighth of the size; this file colours them. Change the palette in Adjust.
// Ten pictures a second are enough for something this slow.
#pragma se pass fps=10
#pragma se input "folds.frag" filter=linear
uniform sampler2D folds;

#include <noise/noise.glsl>

// Dusk: plum, rust, apricot. Sea: ink, teal, foam. Graphite, with a thread
// of gold. They count from 0.
#pragma se control choices="Dusk, Sea, Graphite"
const int PALETTE = 0;

const vec3 DEEP = PALETTE == 0 ? vec3(0.07, 0.03, 0.10) :
	PALETTE == 1 ? vec3(0.01, 0.04, 0.09) : vec3(0.025, 0.028, 0.035);
const vec3 COOL = PALETTE == 0 ? vec3(0.30, 0.10, 0.30) :
	PALETTE == 1 ? vec3(0.03, 0.18, 0.34) : vec3(0.11, 0.12, 0.145);
const vec3 WARM = PALETTE == 0 ? vec3(0.80, 0.30, 0.20) :
	PALETTE == 1 ? vec3(0.06, 0.45, 0.48) : vec3(0.26, 0.25, 0.25);
const vec3 SHEEN = PALETTE == 0 ? vec3(1.00, 0.70, 0.48) :
	PALETTE == 1 ? vec3(0.66, 0.92, 0.84) : vec3(0.90, 0.74, 0.50);

uniform vec2 resolution; // size of the surface in pixels

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	// r: light on the cloth, g: which of the two dyes, b: the sheen.
	vec3 f = texture2D(folds, uv).rgb;
	vec3 color = mix(DEEP, mix(COOL, WARM, f.g), f.r);
	color = mix(color, SHEEN, 0.6 * f.b);
	// One step of noise hides the steps of 8 bits.
	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0;
	gl_FragColor = vec4(color, 1.0);
}
