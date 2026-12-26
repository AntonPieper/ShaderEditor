#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// #night #light #glow #blur

// Bloom: a screen cannot be brighter than white, but light that spills
// over its surroundings looks as if it were. Five small steps, each a
// file that draws into a picture of its own:
// 1. scene.frag  draws the lanterns, at full size;
// 2. bright.frag keeps only what is bright, at 1/16 of the size;
// 3. blur-x.frag blurs that to the sides, and
// 4. blur-y.frag up and down;
// 5. this file   adds the blur to the scene and is what you see.
// Change first: GLOW, then REACH in blur.glsl.
#include <noise/noise.glsl>

const float GLOW = 2.8; // 0 shows the scene as it is

// An input names another pass by its file and reads its picture.
#pragma se input "scene.frag"
uniform sampler2D scene;
// filter=linear smooths the small picture as it is stretched.
#pragma se input "blur-y.frag" filter=linear
uniform sampler2D glow;

uniform vec2 resolution; // size of the screen in pixels

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	vec3 root = texture2D(glow, uv).rgb; // see blur.glsl
	vec3 color = texture2D(scene, uv).rgb + GLOW * root * root;
	// Grain of one step of 8 bits hides the steps in the soft parts.
	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0;
	gl_FragColor = vec4(color, 1.0);
}
