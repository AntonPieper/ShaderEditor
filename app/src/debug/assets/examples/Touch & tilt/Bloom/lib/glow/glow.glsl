// Light that spills over its surroundings, from what is bright in a picture.
// It needs a pass of your own that makes the glow: read glowing.glsl.
//
// A pass of your own makes the glow, say glow.frag: glowing.glsl shows its
// few lines. Read it, and add its light to the scene, below the include of
// glow/glow.glsl:
//   #pragma se input "glow.frag" filter=linear
//   uniform sampler2D glow;
//   color += 2.8 * glowOf(glow, gl_FragCoord.xy / resolution);
//
// From the example Bloom of ShaderEditor, MIT licence.
// Runs in GLSL ES 1.00 and 3.00.

#ifndef LIB_GLOW_GLSL
#define LIB_GLOW_GLSL

#if __VERSION__ >= 300
#define GLOW_READ texture
#else
#define GLOW_READ texture2D
#endif

/// The glow at `uv`, as light to add to the scene.
vec3 glowOf(sampler2D glow, vec2 uv) {
	vec3 root = GLOW_READ(glow, uv).rgb;
	return root * root; // the pass keeps the root: 8 bits are coarse in the dark
}

#endif
