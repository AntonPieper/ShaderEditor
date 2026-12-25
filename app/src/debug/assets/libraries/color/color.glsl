// Colours from numbers.
//
// From the examples of ShaderEditor, MIT licence. The palette is the
// cosine palette Inigo Quilez describes at
// https://iquilezles.org/articles/palettes/ (MIT).
// Pure functions only: no uniforms, no textures, no precision.

#ifndef LIB_COLOR_GLSL
#define LIB_COLOR_GLSL

/// A colour for `t`: `a + b * cos(2 pi (c t + d))`, per channel.
/// @param a the colour in the middle
/// @param b how far it swings to each side
/// @param c how often it repeats while `t` grows by 1
/// @param d where in the swing each channel starts, 1 is a whole turn
vec3 palette(float t, vec3 a, vec3 b, vec3 c, vec3 d) {
	return a + b * cos(6.2831853 * (c * t + d));
}

#endif
