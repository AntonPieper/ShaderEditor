#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// Three solids on a table, in the light of a window.
///
/// Drag to walk round them. They are ray marched: `solids.glsl` says how
/// far any point in space is from the nearest surface and how a ray finds
/// it; this file asks only that, for the light and the shadows too. Change
/// `solids()` there first: move one, add one.
///
/// #3D #raymarching #sdf #light

// Half size: marching is work for every pixel, and soft light hides it.
#pragma se pass scale=0.5 present=linear
#pragma se input "eye.frag"
uniform sampler2D eye; // where one looks from, see there

#include <noise/noise.glsl>
#include <pack/pack.glsl>
#include "solids.glsl"

const vec3 LIGHT = vec3(-0.663, 0.599, 0.449); // towards the window; length 1
const vec3 SUN = vec3(2.6, 2.1, 1.45); // its light, warm
const vec3 ROOM = vec3(0.07, 0.1, 0.155); // light from all around, cool

uniform vec2 resolution; // size of the picture in pixels

// March to the light: 0 where something is in the way, and less than 1
// where the ray only just passes: that is the soft edge of a shadow, the
// softer the further it is from what throws it.
float shadow(vec3 from) {
	float light = 1.0, t = enter(from, LIGHT);
	if (t < 0.0) return 1.0;
	t = max(t, 0.02);
	for (int i = 0; i < 28; ++i) {
		float d = solids(from + t * LIGHT);
		light = min(light, 0.5 + 0.5 * d / (0.11 * t));
		if (light < 0.0 || t > 4.0) break;
		t += clamp(d, 0.02, 0.25);
	}
	light = max(light, 0.0);
	return light * light * (3.0 - 2.0 * light);
}

// Ambient occlusion: in a corner, the distance grows slower than one
// walks away from the surface. Less of the room is seen from there.
float open(vec3 p, vec3 n) {
	float missing = 0.0, weight = 1.0;
	if (length(p.xz) > 2.2) return 1.0; // too far out to notice the solids
	for (int i = 1; i <= 5; ++i) {
		float h = 0.09 * float(i);
		missing += weight * (h - min(solids(p + h * n), p.y + h * n.y));
		weight *= 0.7;
	}
	return clamp(1.0 - 1.1 * missing, 0.0, 1.0);
}

void main(void) {
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / min(resolution.x, resolution.y);

	// The eye, on a sphere around the middle of the group.
	vec4 c = texture2D(eye, vec2(0.5 / 3.0, 0.5));
	float round = 6.2831853 * (unpack(c.rg) - 0.5);
	float up = mix(0.06, 1.2, unpack(c.ba));
	vec3 back = vec3(sin(round) * cos(up), sin(up), cos(round) * cos(up));
	vec3 right = vec3(cos(round), 0.0, -sin(round));
	vec3 from = vec3(0.05, 0.62, 0.1) + 6.0 * back;
	vec3 ray = normalize(p.x * right + p.y * cross(back, right) - 1.95 * back);

	// The table is flat, so its distance along the ray is known at once.
	float table = ray.y < -0.001 ? -from.y / ray.y : 1e3;
	float t = march(from, ray, min(table, 10.0));

	// The wall, lit a little from the window's side.
	vec3 wall = vec3(0.012, 0.011, 0.013) + vec3(0.075, 0.05, 0.034) * exp(-1.6 * length(p - vec2(-0.35, 0.3)));
	vec3 color = wall;
	if (t > 0.0 || table < 40.0) {
		vec3 at = from + (t > 0.0 ? t : table) * ray;
		vec3 n = t > 0.0 ? normal(at) : vec3(0.0, 1.0, 0.0);
		vec3 paint = vec3(0.2, 0.115, 0.07); // the table
		if (t > 0.0) {
			float b = ball(at), k = box(at);
			paint = b < 0.021 ? vec3(0.72, 0.16, 0.05) : k < 0.021 ? vec3(0.13, 0.25, 0.3) : vec3(0.72, 0.62, 0.47);
		}
		float sun = max(dot(n, LIGHT), 0.0);
		sun *= sun > 0.0 ? shadow(at + 0.01 * n) : 0.0;
		// Light the table throws back up, in its own colour.
		vec3 bounce = vec3(0.2, 0.12, 0.07) * max(0.3 - 0.7 * n.y, 0.0) * exp(-at.y);
		color = paint * (SUN * sun + (ROOM * (0.6 + 0.4 * n.y) + bounce) * open(at, n));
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
