#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// Three solids on a table, in the light of a window. Drag to walk round
/// them. Change `map()` first: move a solid, add one.
///
/// #3D #raymarching #sdf #light

// Half size: marching is work for every pixel, and soft light hides it.
#pragma se pass scale=0.5 present=linear
#pragma se input "eye.frag"
uniform sampler2D eye; // where one looks from, see there

#include <drag/drag.glsl>
#include <march/march.glsl>
#include <noise/noise.glsl>

const vec3 LIGHT = vec3(-0.663, 0.599, 0.449); // towards the window; length 1
const vec3 SUN = vec3(2.6, 2.1, 1.45); // its light, warm
const vec3 ROOM = vec3(0.07, 0.1, 0.155); // light from all around, cool
const vec3 MIDDLE = vec3(0.05, 0.75, 0.1); // of the ball of air that holds all three

uniform vec2 resolution; // size of the picture in pixels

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
	return max(dot(vec2(length(p.xz), p.y), vec2(0.953, 0.303)), -p.y - 1.75);
}

// The table is y = 0. No ray has to march to it, so it lies out of the way
// until one asks how dark it is where the solids stand on it.
float lowered = 1e3;

float map(vec3 p) {
	return min(min(p.y + lowered, ball(p)), min(box(p), cone(p)));
}

void main(void) {
	float side = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / side;
	vec3 from, ray;
	orbit(p, vec3(0.05, 0.62, 0.1), dragged(eye) * vec2(6.2831853, 1.0), 6.0, 1.95, from, ray);

	// The table is flat, so its distance along the ray is known at once.
	float table = ray.y < -0.001 ? -from.y / ray.y : 1e3;
	vec2 air = inBall(from, ray, MIDDLE, 1.75);
	float t = march(from, ray, vec2(air.x, min(air.y, table)), 1.0 / (1.95 * side));

	// The wall, lit a little from the window's side.
	vec3 wall = vec3(0.012, 0.011, 0.013) + vec3(0.075, 0.05, 0.034) * exp(-1.6 * length(p - vec2(-0.35, 0.3)));
	vec3 color = wall;
	if (t > 0.0 || table < 40.0) {
		vec3 at = from + (t > 0.0 ? t : table) * ray;
		vec3 n = t > 0.0 ? normalAt(at, 0.002) : vec3(0.0, 1.0, 0.0);
		vec3 paint = vec3(0.2, 0.115, 0.07); // the table
		if (t > 0.0) {
			float b = ball(at), k = box(at);
			paint = b < 0.021 ? vec3(0.72, 0.16, 0.05) : k < 0.021 ? vec3(0.13, 0.25, 0.3) : vec3(0.72, 0.62, 0.47);
		}
		float sun = max(dot(n, LIGHT), 0.0);
		vec3 off = at + 0.01 * n;
		if (sun > 0.0) sun *= softShadow(off, LIGHT, inBall(off, LIGHT, MIDDLE, 1.75), 0.11);
		// Light the table throws back up, in its own colour.
		vec3 bounce = vec3(0.2, 0.12, 0.07) * max(0.3 - 0.7 * n.y, 0.0) * exp(-at.y);
		lowered = 0.0;
		float open = length(at.xz) > 2.2 ? 1.0 : occlusion(at, n, 0.45);
		color = paint * (SUN * sun + (ROOM * (0.6 + 0.4 * n.y) + bounce) * open);
		// A little shine, most on the ball.
		vec3 middle = normalize(LIGHT - ray);
		color += (t > 0.0 && ball(at) < 0.021 ? 0.35 : 0.04) * sun * pow(max(dot(n, middle), 0.0), 60.0);
		// The table runs out into the dark of the room.
		if (t < 0.0) color = mix(color, wall, smoothstep(0.8, 4.2, length(at.xz)));
	}

	color = color / (1.0 + 0.3 * color); // bright parts roll off softly
	color = pow(color, vec3(1.0 / 2.2)); // light to the screen's scale
	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0; // against banding
	gl_FragColor = vec4(color, 1.0);
}
