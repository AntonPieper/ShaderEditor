// Functions of this library, for any shader.

// Light around a point, 1.0 in its middle.
float glow(vec2 p, float size) {
	return exp(-length(p) / size);
}
