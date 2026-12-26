#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// Ink that drifts and curls on dark paper; a finger adds more.
///
/// 1. `flow.frag`: how the water moves, in a very small picture
/// 2. `ink.frag`: moves its own picture of the frame before along it
/// 3. this file: lays that ink on the paper
///
/// Tilt the phone and the ink runs down. Change first: Adjust.
///
/// #water #fluid #paper

#pragma se pass fps=30
#pragma se input "ink.frag" filter=linear
uniform sampler2D ink;
// The paper's grain, one texel per pixel, tiled.
#pragma se input "textures/noise.png" wrap=repeat
uniform sampler2D paper;

uniform vec2 resolution; // size of the screen in pixels

void main(void) {
	vec4 here = texture2D(ink, gl_FragCoord.xy / resolution);
	float grain = texture2D(paper, gl_FragCoord.xy / 256.0).r - 0.5;
	vec3 base = vec3(0.04, 0.05, 0.08) + 0.03 * grain;
	// Thin ink lets the paper through; rough paper takes a little more.
	// The square keeps the threads apart, and the 9 keeps them bright.
	// Toned down, so icons stay readable on top of it.
	float covers = 1.0 - exp(-(9.0 + 3.0 * grain) * here.a * here.a);
	gl_FragColor = vec4(mix(base, 0.78 * here.rgb, covers), 1.0);
}
