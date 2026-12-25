// Pseudo-random numbers and smooth value noise in 2D.
//
// From the examples of ShaderEditor, MIT licence.
// hash21 is "Hash without Sine", (c) 2014 David Hoskins, MIT licence.
// Pure functions only: no uniforms, no textures, no precision.

#ifndef LIB_NOISE_GLSL
#define LIB_NOISE_GLSL

/// A number in 0..1 that looks random for each `p`; float arithmetic only,
/// so it works in GLSL ES 1.00. At whole numbers it repeats every 10000 along
/// each axis.
float hash21(vec2 p) {
	// fract() written out: with fract() a compiler may round the same corner
	// differently for the cells on its two sides, and the noise tears there.
	vec2 w = p * 0.1031;
	w -= floor(w + 1e-6);
	vec3 q = w.xyx;
	q += q.x * (q.y + 33.33) + q.y * (q.z + 33.33) + q.z * (q.x + 33.33);
	return fract((q.x + q.y) * q.z);
}

/// Smooth noise in 0..1: random values at whole numbers, blended in
/// between.
float valueNoise(vec2 p) {
	vec2 i = floor(p);
	vec2 f = fract(p);
	vec2 u = f * f * (3.0 - 2.0 * f);
	return mix(mix(hash21(i), hash21(i + vec2(1.0, 0.0)), u.x),
		mix(hash21(i + vec2(0.0, 1.0)), hash21(i + vec2(1.0, 1.0)), u.x),
		u.y);
}

/// Four octaves of value noise, each twice as fine and half as strong:
/// clouds, in 0..1.
float fbm(vec2 p) {
	float sum = 0.0;
	float amplitude = 0.5;
	for (int i = 0; i < 4; ++i) {
		sum += amplitude * valueNoise(p);
		p = p * 2.0 + vec2(17.0, 31.0);
		amplitude *= 0.5;
	}
	return sum / 0.9375;
}

#endif
