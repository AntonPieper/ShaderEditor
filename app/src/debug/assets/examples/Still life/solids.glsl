#ifndef SOLIDS_GLSL
#define SOLIDS_GLSL

// The three solids, and marching. No mesh, only distances: negative
// inside, 0 on the surface. The table is y = 0. The common formulas are
// those at https://iquilezles.org/articles/distfunctions/ (MIT).
float ball(vec3 p) {
	return length(p - vec3(-0.12, 0.42, 0.78)) - 0.42;
}

float box(vec3 p) {
	p -= vec3(0.72, 0.5, -0.05);
	p.xz = mat2(0.86, 0.51, -0.51, 0.86) * p.xz; // turned by 31 degrees
	vec3 d = abs(p) - 0.46;
	return length(max(d, 0.0)) + min(max(d.x, max(d.y, d.z)), 0.0) - 0.04;
}

float cone(vec3 p) {
	p -= vec3(-0.62, 1.75, -0.35); // the tip
	// Never more than the real distance, which is all marching needs.
	return max(dot(vec2(length(p.xz), p.y), vec2(0.953, 0.303)), -p.y - 1.75);
}

float solids(vec3 p) {
	return min(ball(p), min(box(p), cone(p)));
}

// Where a ray enters the ball of air that holds all three solids, or -1 if
// it passes by: then there is nothing to march for, and most do.
float enter(vec3 from, vec3 ray) {
	vec3 m = from - vec3(0.05, 0.75, 0.1);
	float b = dot(m, ray);
	float h = b * b - dot(m, m) + 1.75 * 1.75;
	return h < 0.0 || b > sqrt(h) ? -1.0 : max(0.0, -b - sqrt(h));
}

// Which way the surface faces: where the distance grows fastest.
vec3 normal(vec3 p) {
	vec2 e = vec2(0.002, -0.002);
	return normalize(e.xyy * solids(p + e.xyy) + e.yyx * solids(p + e.yyx)
		+ e.yxy * solids(p + e.yxy) + e.xxx * solids(p + e.xxx));
}

// March. The distance is a step that cannot hit anything, so take it, ask
// again, and stop when it is next to nothing. -1 when nothing was hit.
float march(vec3 from, vec3 ray, float end) {
	float t = enter(from, ray);
	if (t < 0.0) return -1.0;
	float closest = 1.0, there = -1.0;
	for (int i = 0; i < 32; ++i) {
		float d = solids(from + t * ray);
		if (d < 0.0012 * t) return t; // about a pixel
		if (d < closest) { closest = d; there = t; }
		t += d;
		if (t > end) return -1.0;
	}
	// A ray that just skims an edge takes many small steps. When it runs
	// out of rounds, it counts as a hit where it was closest.
	return closest < 0.02 ? there : -1.0;
}

#endif
