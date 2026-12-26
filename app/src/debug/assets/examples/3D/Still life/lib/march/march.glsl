// Solids from a distance function: you write `map`, how far a point is from
// your nearest surface, and this finds, lights and shades it.
//
// A whole shader, below its precision and the include of march/march.glsl:
//   uniform vec2 resolution;
//   float map(vec3 p) { return length(p) - 1.0; } // a ball
//   void main() {
//     float side = min(resolution.x, resolution.y), pixel = 0.5 / side;
//     vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / side;
//     vec3 middle = vec3(0.0), sun = vec3(-0.6, 0.64, 0.48), eye, ray;
//     orbit(p, middle, vec2(0.5, 0.4), 5.0, 2.0, eye, ray);
//     float t = march(eye, ray, inBall(eye, ray, middle, 1.1), pixel);
//     float light = 0.0;
//     if (t > 0.0) {
//       vec3 at = eye + t * ray, n = normalAt(at, pixel * t);
//       light = 0.2 * occlusion(at, n, 0.5) + max(dot(n, sun), 0.0)
//         * softShadow(at + 0.01 * n, sun, vec2(0.0, 3.0), 0.1);
//     }
//     gl_FragColor = vec4(vec3(light), 1.0);
//   }
// Made for solids about 1 large: `k * map(p / k)` makes yours k times as large.
//
// From the example Still life of ShaderEditor, MIT licence. Normal, shadow
// and occlusion follow Inigo Quilez, https://iquilezles.org/articles/ (MIT).
// Pure functions only: no uniforms, no textures, no precision.

#ifndef LIB_MARCH_GLSL
#define LIB_MARCH_GLSL

// The most steps of a ray; #define another number before including this.
#ifndef MARCH_STEPS
#define MARCH_STEPS 48
#endif

/// Yours to write: how far `p` is from the nearest surface, negative
/// inside. Less than the real distance is allowed, more leaves holes.
float map(vec3 p);

/// The eye and its ray for the point `p` of the picture (0,0 the middle, 1
/// the short side), on a circle around `middle`.
/// @param turn how far round and how far up, in radians
/// @param away the distance of the eye from `middle`
/// @param zoom 1 sees wide, 2 is a usual lens, more is a telephoto
void orbit(vec2 p, vec3 middle, vec2 turn, float away, float zoom,
		out vec3 eye, out vec3 ray) {
	vec2 c = cos(turn), s = sin(turn);
	vec3 back = vec3(s.x * c.y, s.y, c.x * c.y);
	vec3 right = vec3(c.x, 0.0, -s.x);
	eye = middle + away * back;
	ray = normalize(p.x * right + p.y * cross(back, right) - zoom * back);
}

/// Where a ray is inside a ball: x where it enters, y where it leaves, and
/// y below x where it passes by. March only there: most rays pass by.
vec2 inBall(vec3 eye, vec3 ray, vec3 middle, float radius) {
	vec3 m = eye - middle;
	float b = dot(m, ray);
	float h = b * b - dot(m, m) + radius * radius;
	if (h < 0.0) return vec2(1.0, -1.0);
	h = sqrt(h);
	return vec2(max(-b - h, 0.0), h - b);
}

/// How far along the ray the first surface is, to about a pixel, or -1. Which
/// of your solids it is, ask them there: the one with the least distance.
/// @param range from where to where to look, as inBall gives it
/// @param pixel how large a pixel is at distance 1: 1 / (zoom * short side)
float march(vec3 eye, vec3 ray, vec2 range, float pixel) {
	float t = range.x, closest = 1e9, there = -1.0;
	for (int i = 0; i < MARCH_STEPS; ++i) {
		if (t > range.y) return -1.0;
		// Nothing is nearer than d, so a step of d cannot pass through.
		float d = map(eye + t * ray);
		if (d < 0.7 * pixel * t) return t;
		// By how much the ray misses, in pixels: a ray that skims an edge
		// takes many small steps, and may run out of them.
		if (d < closest * t) {
			closest = d / t;
			there = t;
		}
		t += d;
	}
	return closest < 10.0 * pixel ? there : -1.0;
}

/// Which way the surface at `p` faces; length 1.
/// @param size over how much it is measured: about a pixel there, `pixel * t`
vec3 normalAt(vec3 p, float size) {
	vec2 e = vec2(size, -size);
	return normalize(e.xyy * map(p + e.xyy) + e.yyx * map(p + e.yyx)
		+ e.yxy * map(p + e.yxy) + e.xxx * map(p + e.xxx));
}

/// How much of a lamp `p` sees, 0..1.
/// @param p a little off the surface, or it shades itself: `at + 0.01 * n`
/// @param light the way to the lamp, length 1
/// @param range from where to where something may be in the way
/// @param size how large the lamp looks: 0.02 is the sun, 0.2 a window
float softShadow(vec3 p, vec3 light, vec2 range, float size) {
	float seen = 1.0, t = max(range.x, 0.02);
	float most = max(0.25, (range.y - t) / 28.0); // or a long way ends early
	for (int i = 0; i < 28; ++i) {
		if (t > range.y) break;
		float d = map(p + t * light);
		seen = min(seen, 0.5 + 0.5 * d / (size * t));
		if (seen < 0.0) return 0.0;
		t += clamp(d, 0.02, most);
	}
	return seen * seen * (3.0 - 2.0 * seen);
}

/// How open the place `p` is, 0..1: less in corners and under things.
/// @param n which way it faces
/// @param reach how far away things still count
float occlusion(vec3 p, vec3 n, float reach) {
	float missing = 0.0, weight = 1.0;
	for (int i = 1; i <= 5; ++i) {
		float h = 0.2 * reach * float(i);
		missing += weight * (h - map(p + h * n));
		weight *= 0.7;
	}
	return clamp(1.0 - 0.5 * missing / reach, 0.0, 1.0);
}

#endif
