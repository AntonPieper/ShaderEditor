/// What the files of the shoal agree on. Places are in units of the
/// picture's short side, 0,0 in its lower left corner.

const float FEEL = 0.145; // how far a fish feels the others

// The upper right corner, asked of any pass that has the picture's shape.
vec2 corner(sampler2D like) {
	vec2 size = vec2(textureSize(like, 0));
	return size / min(size.x, size.y);
}

ivec2 pixelOf(int fish) {
	return ivec2(fish % 32, fish / 32);
}
