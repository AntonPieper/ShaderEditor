// A pear and a ball on a table, as bright as a lamp at the upper left
// makes them: what is drawn when there is no camera to draw from.

#include "../lib/sdf.glsl"

// The brightness of a round body: d is the distance to its edge, below
// 0 inside, r how thick it is, side where the pixel lies on it, -1..1.
float body(float d, float r, vec2 side) {
	float z = sqrt(clamp(-d * (2.0 * r + d), 0.0, r * r)) / r;
	float light = dot(normalize(vec3(side * (1.0 - 0.6 * z), z + 0.05)), vec3(-0.55, 0.55, 0.63));
	return 0.12 + 0.9 * max(light, 0.0) + 0.12 * (1.0 - z);
}

// p is 0 in the middle, 1 along the screen's short side.
float stillLife(vec2 p) {
	// The wall and the table, and the shadows on it.
	float bright = p.y > -0.08 ? 0.82 - 0.25 * p.x : 0.92;
	vec2 s = (p - vec2(0.02, -0.225)) / vec2(0.30, 0.045);
	bright *= 0.35 + 0.65 * smoothstep(0.3, 1.1, length(s - vec2(0.12 * s.y, 0.0)));
	s = (p - vec2(0.33, -0.275)) / vec2(0.2, 0.035);
	bright *= 0.35 + 0.65 * smoothstep(0.3, 1.1, length(s));

	// The pear: two balls, melted together, and a stalk.
	vec2 q = p - vec2(-0.12, -0.07);
	float pear = smoothUnion(sdCircle(q, 0.17), sdCircle(q - vec2(0.015, 0.21), 0.085), 0.13);
	float stalk = sdRoundBox(q - vec2(0.03 + 0.35 * (q.y - 0.3) * (q.y - 0.3) * 8.0, 0.33), vec2(0.007, 0.055), 0.004);
	bright = mix(0.15, bright, smoothstep(0.0, 0.004, stalk));
	vec2 side = vec2(q.x / (0.17 - 0.3 * max(q.y, 0.0)), (q.y - 0.05) / 0.25);
	bright = mix(body(pear, 0.16, side), bright, smoothstep(0.0, 0.004, pear));

	// The ball in front of it.
	q = p - vec2(0.2, -0.17);
	float ball = sdCircle(q, 0.105);
	return mix(body(ball, 0.105, q / 0.105), bright, smoothstep(0.0, 0.004, ball));
}
