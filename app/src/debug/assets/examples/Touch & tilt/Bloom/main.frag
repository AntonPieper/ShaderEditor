#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// #night #light #glow #blur

// Bloom: a screen cannot be brighter than white, but light that spills
// over its surroundings looks as if it were. scene.frag draws the lanterns,
// glow.frag their glow, by the library `glow`.
// Change first: Adjust, then the last number in glow.frag, how wide it is.
#include <noise/noise.glsl>
#include <glow/glow.glsl>

// 0 shows the scene as it is.
#pragma se control "Glow" min=0.0 max=5.0
const float GLOW = 2.8;

#pragma se input "scene.frag"
uniform sampler2D scene;
#pragma se input "glow.frag" filter=linear
uniform sampler2D glow;

uniform vec2 resolution; // size of the screen in pixels

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	vec3 color = texture2D(scene, uv).rgb + GLOW * glowOf(glow, uv);
	// Grain of one step of 8 bits hides the steps in the soft parts.
	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0;
	gl_FragColor = vec4(color, 1.0);
}
