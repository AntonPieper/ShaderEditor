// A height, -1..1, in two channels of 8 bits: one would be too coarse,
// and small waves would stop. Still water is exactly 128 and 0.
vec2 pack(float height) {
	float v = clamp(height, -0.99, 0.98) * 127.0 + 128.0;
	return vec2(floor(v) / 255.0, fract(v));
}

float unpack(vec2 stored) {
	return (floor(stored.x * 255.0 + 0.5) + stored.y - 128.0) / 127.0;
}
