// Numbers in two channels of a picture.
//
// From the examples of ShaderEditor, MIT licence.
// A channel of a pass holds 256 steps, too coarse for what changes a
// little in every frame. Two of them hold 65536: the first the number,
// the second what the first leaves over, 255 times finer.
// Unpacking only adds and multiplies, so a picture of packed numbers may
// be read with filter=linear: the blend of two is the blend unpacked.
// Pure functions only: no uniforms, no textures, no precision.

#ifndef LIB_PACK_GLSL
#define LIB_PACK_GLSL

/// `v`, clamped to 0..1, in two channels: the first coarse, the second what
/// it leaves over.
vec2 pack(float v) {
	float x = clamp(v, 0.0, 1.0) * 255.0;
	return vec2(floor(x) / 255.0, fract(x));
}

/// The number that `pack` has put into the two channels `c`.
float unpack(vec2 c) {
	return c.x + c.y / 255.0;
}

#endif
