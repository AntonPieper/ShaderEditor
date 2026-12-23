// The signs on the buttons, as distances to their outlines: 24 units wide,
// drawn with the same stroke.

float edge(vec2 p, vec2 a, vec2 b) {
	vec2 d = b - a;
	return distance(p, a + d * clamp(dot(p - a, d) / dot(d, d), 0.0, 1.0));
}

float box(vec2 p, vec2 half_, float round_) {
	vec2 q = abs(p) - half_ + round_;
	return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - round_;
}

const float STROKE = 0.95;

float playing(vec2 p) {
	vec2 q = vec2(p.x + 3.0, abs(p.y));
	return max(-q.x, dot(q, vec2(0.53, 0.848)) - 5.8) - 1.0;
}

float icon(int part, vec2 p, bool paused) {
	if (part == ERASE) {
		vec2 q = mat2(0.707, 0.707, -0.707, 0.707) * (p - vec2(0.0, 1.5));
		float d = abs(box(q, vec2(8.5, 5.0), 1.8)) - STROKE;
		d = min(d, edge(q, vec2(-2.0, -5.0), vec2(-2.0, 5.0)) - STROKE);
		return min(d, edge(p, vec2(-1.0, -9.0), vec2(9.0, -9.0)) - STROKE);
	}
	if (part == INSPECT) {
		return min(abs(length(p - vec2(-2.0, 2.0)) - 6.5) - STROKE, edge(p, vec2(3.0, -3.0), vec2(8.5, -8.5)) - STROKE - 0.3);
	}
	if (part == STEP) {
		return min(playing(p + vec2(3.0, 0.0)), box(p - vec2(7.0, 0.0), vec2(1.3, 7.5), 1.0));
	}
	if (part == PAUSE) {
		return paused ? playing(p) : box(vec2(abs(p.x) - 4.0, p.y), vec2(1.8, 7.5), 1.0);
	}
	// The menu: two sliders.
	vec2 q = p.y > 0.0 ? p - vec2(0.0, 4.5) : -p - vec2(0.0, 4.5);
	float knob = length(q - vec2(3.5, 0.0));
	return min(max(edge(q, vec2(-9.0, 0.0), vec2(9.0, 0.0)) - STROKE, 3.0 - knob), abs(knob - 3.0) - STROKE);
}
