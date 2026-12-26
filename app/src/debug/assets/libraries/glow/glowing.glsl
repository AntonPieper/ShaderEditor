// The inside of the pass that makes a glow, for a file of your own:
//   #pragma se pass scale=0.0625 steps=3
//   #pragma se input "scene.frag" filter=linear
//   uniform sampler2D scene;
//   #pragma se input self filter=linear
//   uniform sampler2D self;
//   #include <glow/glowing.glsl>
//   void main() { gl_FragColor = glowing(scene, self, 0.45, 0.85, 0.2); }
// It has the uniforms it needs: do not declare those again in that file.
//
// It runs three times a frame: what is bright, that blurred to the sides,
// and that up and down; alpha says which of them a picture holds. A round blur of 17 x 17 reads is the same as 17
// along x and then 17 along y: 34 instead of 289. A sixteenth of the size
// is 1/256 of the pixels; the glow is soft, so nothing is lost.
//
// From the example Bloom of ShaderEditor, MIT licence.
// Runs in GLSL ES 1.00 and 3.00, also where a fragment shader has no highp.

#ifndef LIB_GLOWING_GLSL
#define LIB_GLOWING_GLSL

#include "glow.glsl"

#ifdef GL_FRAGMENT_PRECISION_HIGH
#define GLOW_HIGH highp
#else
#define GLOW_HIGH mediump
#endif

uniform GLOW_HIGH vec2 resolution; // size of this pass's picture

/// The pixel this pass draws, `scale=0.0625 steps=3`.
/// @param self this pass, `#pragma se input self filter=linear`
/// @param from what is darker than this does not glow
/// @param full what is brighter than this glows whole
/// @param reach how far the glow goes; 1 is the short side of the screen
vec4 glowing(sampler2D scene, sampler2D self, float from, float full,
		GLOW_HIGH float reach) {
	GLOW_HIGH vec2 uv = gl_FragCoord.xy / resolution;
	// 1/4: this picture holds what is bright; 1/2: blurred to the sides too.
	float held = GLOW_READ(self, uv).a;
	bool sides = abs(held - 0.25) < 0.1;
	vec3 sum = vec3(0.0);
	if (!sides && abs(held - 0.5) >= 0.1) {
		// 4 x 4 reads, each of 2 x 2 pixels, spread over the 16 x 16 this
		// pixel stands for, so that a small light does not flicker.
		for (int y = 0; y < 4; ++y) {
			for (int x = 0; x < 4; ++x) {
				GLOW_HIGH vec2 to = (vec2(float(x), float(y)) - 1.5) / 4.0;
				vec3 c = GLOW_READ(scene, (gl_FragCoord.xy + to) / resolution).rgb;
				sum += c * smoothstep(from, full, max(c.r, max(c.g, c.b)));
			}
		}
		return vec4(sqrt(sum / 16.0), 0.25);
	}
	GLOW_HIGH vec2 way = (sides ? vec2(1.0, 0.0) : vec2(0.0, 1.0)) * reach
		* min(resolution.x, resolution.y) / resolution;
	float total = 0.0;
	for (int i = -8; i <= 8; ++i) {
		float x = float(i) / 8.0;
		float weight = exp(-5.0 * x * x); // a bell: near reads count more
		vec3 root = GLOW_READ(self, uv + x * way).rgb;
		sum += weight * root * root;
		total += weight;
	}
	return vec4(sqrt(sum / total), sides ? 0.5 : 1.0);
}

#endif
