// Signed distances to 2D shapes, and a way to join them.
// A distance is negative inside a shape, 0 on its edge and positive
// outside, in the units of p.
//
// From the examples of ShaderEditor, MIT licence. The formulas are
// the common ones Inigo Quilez describes at
// https://iquilezles.org/articles/distfunctions2d/ (MIT).
// Pure functions only: no uniforms, no textures, no precision.

#ifndef LIB_SDF_GLSL
#define LIB_SDF_GLSL

/// The signed distance from `p` to a circle of radius `r` around 0,0,
/// negative inside.
float sdCircle(vec2 p, float r) {
	return length(p) - r;
}

/// The signed distance from `p` to a box from `-b` to `b` with corners
/// rounded by `r`, negative inside.
float sdRoundBox(vec2 p, vec2 b, float r) {
	vec2 d = abs(p) - b + r;
	return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - r;
}

/// The union of the shapes at distances `a` and `b`, melted together where
/// the two differ by less than `k`, which is above 0.
float smoothUnion(float a, float b, float k) {
	float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
	return mix(b, a, h) - k * h * (1.0 - h);
}

#endif
