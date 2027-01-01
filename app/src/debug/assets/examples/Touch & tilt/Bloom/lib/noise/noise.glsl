// Pseudo-random numbers and smooth value noise in 2D.
//
// From the examples of ShaderEditor, MIT licence.
// The hash functions are "Hash without Sine", (c) 2014 David Hoskins,
// MIT licence. Their names count numbers in, then numbers out.
// Pure functions only: no uniforms, no textures, no precision. Their numbers
// need highp: in 16-bit mediump only a handful of them are left. At zero
// every hash gives 0.

#ifndef LIB_NOISE_GLSL
#define LIB_NOISE_GLSL

/// A number in 0..1 that looks random for each `p`; float arithmetic only,
/// so it works in GLSL ES 1.00. At whole numbers it repeats every 10000 along
/// each axis.
float hash21(vec2 p) {
	// A vec2: from a vec3 of the same numbers some compilers round one corner
	// in two ways, and the noise tears between cells.
	vec3 q = fract(p * 0.1031).xyx;
	q += q.x * (q.y + 33.33) + q.y * (q.z + 33.33) + q.z * (q.x + 33.33);
	return fract((q.x + q.y) * q.z);
}

/// A number in 0..1 that looks random for each `p`. At whole numbers its
/// pattern comes round after 10000: use it up to 10000 either way. At 100000
/// only some 1000 different numbers are left.
float hash11(float p) {
	p = fract(p * 0.1031);
	p *= p + 33.33;
	p *= p + p;
	return fract(p);
}

/// Four such numbers for each `p`, for what one thing needs: place, speed,
/// size. At whole numbers their pattern comes round after 10000: use it up to
/// 10000 either way. They stay even up to 1000000.
vec4 hash14(float p) {
	vec4 q = fract(p * vec4(0.1031, 0.1030, 0.0973, 0.1099));
	q += dot(q, q.wzxy + 33.33);
	return fract((q.xxyz + q.yzzw) * q.zywx);
}

/// Four numbers in 0..1 for each `p`, for what stands in a grid. At whole
/// numbers their pattern comes round after 10000 along each axis: use it up
/// to 10000 either way. At 10000000 only some 100 to 250 numbers are left.
/// hash24(vec2(n)) is hash14(n): where a shader uses both for different
/// things, shift one, as in hash14(n + 0.5).
vec4 hash24(vec2 p) {
	vec4 q = fract(p.xyxy * vec4(0.1031, 0.1030, 0.0973, 0.1099));
	q += dot(q, q.wzxy + 33.33);
	return fract((q.xxyz + q.yzzw) * q.zywx);
}

/// A number in 0..1 for each point in space, or each place and moment. At
/// whole numbers its pattern comes round after 10000 along each axis: use it
/// up to 10000 either way. At 100000 only some 1000 numbers are left.
float hash31(vec3 p) {
	p = fract(p * 0.1031);
	p += dot(p, p.zyx + 31.32);
	return fract((p.x + p.y) * p.z);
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
