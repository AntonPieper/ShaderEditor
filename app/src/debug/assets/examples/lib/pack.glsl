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

// 0..1 into two channels.
vec2 pack(float v) {
	float x = clamp(v, 0.0, 1.0) * 255.0;
	return vec2(floor(x) / 255.0, fract(x));
}

// And back.
float unpack(vec2 c) {
	return c.x + c.y / 255.0;
}

// Both numbers of a picture that holds two: one in red and green, one in
// blue and alpha.
vec2 unpackTwo(vec4 c) {
	return vec2(c.r + c.g / 255.0, c.b + c.a / 255.0);
}

// Two numbers in -1..1 into four channels. 0 is kept exactly.
vec4 packSigned(vec2 v) {
	vec2 x = v * 0.5 + 128.0 / 255.0;
	return vec4(pack(x.x), pack(x.y));
}

// And back.
vec2 unpackSigned(vec4 c) {
	return (unpackTwo(c) - 128.0 / 255.0) * 2.0;
}

#endif
