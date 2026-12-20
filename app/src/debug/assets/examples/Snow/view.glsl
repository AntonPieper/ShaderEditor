// Where one looks from, shared by the passes that shift with it.

// How far one looks around to the right, about -1..1.
float lean(vec2 resolution, vec2 offset, vec3 gravity) {
	// gravity points up, along the phone's own axes: x to its right
	// edge, y to its top. They do not turn with the screen, so in
	// landscape the edge that is up says which way it was turned.
	// Only left and right count: how far one leans it back to read, or
	// that it lies on a table, changes nothing.
	float right = resolution.x > resolution.y
		? (gravity.x < 0.0 ? gravity.y : -gravity.y)
		: gravity.x;
	return clamp(right / 9.81, -0.7, 0.7) + 0.8 * (offset.x - 0.5);
}

// A picture as one sees it from there. It is drawn a tenth wider than
// the screen, so that there is something to see beyond the edge.
vec2 shifted(vec2 uv, float view, float nearness) {
	return vec2(0.5 + (uv.x - 0.5) * 0.9 + 0.045 * clamp(view, -1.1, 1.1) * nearness, uv.y);
}
