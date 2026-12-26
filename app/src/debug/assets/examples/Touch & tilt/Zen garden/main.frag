#version 300 es
precision highp float;

/// A garden of sand that a finger rakes.
///
/// Pull a finger through it; the two buttons keep the garden and bring one
/// back. sand.frag remembers the grooves, here the light falls on them.
/// Change first: LIGHT, SAND, and the stones in garden.glsl.
///
/// #sand #calm #game

#pragma se pass orientation=portrait
#pragma se ask "ask.frag"
#pragma se input "sand.frag" filter=linear
uniform sampler2D sand;
#pragma se input "rake.frag"
uniform sampler2D rake;

#include <pack/pack.glsl>
#include <noise/noise.glsl>
#include "garden.glsl"

const vec2 LIGHT = vec2(-0.55, 0.835); // where the low sun stands; length 1
const vec3 SAND = vec3(0.80, 0.73, 0.62);
const vec3 WOOD = vec3(0.47, 0.29, 0.17);

uniform vec2 resolution; // size of the picture in pixels
uniform int canSave; // 1 where the app answers the buttons
out vec4 color;

vec2 remembered(int y) {
	vec4 c = texelFetch(rake, ivec2(0, y), 0);
	return vec2(unpack(c.rg), unpack(c.ba));
}

// How far p is outside a box around 0,0 of half the size b.
float box(vec2 p, vec2 b) {
	vec2 d = abs(p) - b;
	return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0);
}

// The rake: a bar across, and a stick that leads past the finger.
float wood(vec2 p, vec2 at, vec2 way) {
	vec2 q = vec2(dot(p - at, vec2(-way.y, way.x)), dot(p - at, way));
	return min(box(q, vec2(RAKE, 0.012)), box(q - vec2(0.0, 0.24), vec2(0.008, 0.24))) - 0.004;
}

// The sign on a button: an arrow into a tray, or a folder.
float mark(vec2 q, bool save) {
	if (save) {
		float tray = max(box(q + vec2(0.0, 0.014), vec2(0.030, 0.016)),
			-box(q + vec2(0.0, 0.006), vec2(0.024, 0.018)));
		float head = max(abs(q.x) - (q.y + 0.014), q.y - 0.004);
		return min(tray, min(head, box(q - vec2(0.0, 0.018), vec2(0.004, 0.016))));
	}
	return min(box(q + vec2(0.0, 0.004), vec2(0.030, 0.019)),
		box(q - vec2(-0.017, 0.017), vec2(0.013, 0.008)));
}

void main() {
	float unit = min(resolution.x, resolution.y);
	vec2 edge = 0.5 * resolution / unit;
	vec2 p = gl_FragCoord.xy / unit - edge;
	float px = 1.0 / unit;
	float grain = hash21(gl_FragCoord.xy);

	// Sand that rises towards the sun is bright, the other side dark.
	vec2 slope = 2.0 * texture(sand, gl_FragCoord.xy / resolution).rg - 1.0;
	float light = 1.05 + 0.30 * dot(slope, -LIGHT);
	light -= 0.15 * dot(slope, slope); // steep sand sees less of the sky
	light += 0.10 * (valueNoise(5.0 * p + 20.0) - 0.5) + 0.13 * (grain - 0.5);
	light -= 0.25 * step(0.985, grain); // a dark grain here and there
	color = vec4(SAND * light, 1.0);

	// The stones: their shadows, on the side away from the sun, and which
	// of them is here.
	int here = -1;
	for (int i = 0; i < 4; ++i) {
		float shadow = length(onStone(p + 0.35 * STONES[i].z * LIGHT, edge, i));
		color.rgb *= 1.0 - 0.55 * smoothstep(1.15, 0.75, shadow);
		here = length(onStone(p, edge, i)) < 1.05 ? i : here;
	}
	if (here >= 0) {
		// Round as a loaf: flat on top, steep at the rim.
		float rim = length(onStone(p, edge, here));
		vec2 lean = normalize(p - STONES[here].xy * edge + 1e-6) * rim * rim * rim;
		float rough = fbm(26.0 * p + 60.0 + 9.0 * float(here));
		float bright = 0.42 + 0.42 * dot(lean, LIGHT) + 0.5 * (rough - 0.5);
		vec3 stone = mix(vec3(0.30, 0.31, 0.33), vec3(0.62, 0.60, 0.56), bright);
		float moss = smoothstep(0.58, 0.72, valueNoise(11.0 * p + 40.0) + 0.3 * lean.y);
		stone = mix(stone, vec3(0.25, 0.32, 0.12), 0.8 * moss) * (0.55 + 0.8 * bright);
		color.rgb = mix(color.rgb, stone, smoothstep(1.0 + 2.0 * px / STONES[here].z, 1.0, rim));
	}

	vec2 way = 2.0 * remembered(1) - 1.0;
	vec2 at = remembered(0) * 2.0 * edge - edge;
	if (remembered(0).x > 0.0 && length(way) > 0.5) {
		color.rgb *= 1.0 - 0.5 * smoothstep(0.012, -0.004, wood(p + 0.03 * LIGHT, at, way));
		color.rgb = mix(color.rgb, WOOD * (0.9 + 0.3 * grain), smoothstep(px, -px, wood(p, at, way)));
	}

	for (float side = -1.0; side < 2.0 && canSave == 1; side += 2.0) {
		vec2 q = p - button(side, edge);
		if (length(q) < 1.3 * BUTTON) {
			// A slice of a branch, with its rings, and the sign burnt in.
			color.rgb *= 1.0 - 0.5 * smoothstep(1.1, 0.9, length(q + 0.012 * LIGHT) / BUTTON);
			vec3 slice = vec3(0.78, 0.60, 0.40) * (0.92 + 0.08 * sin(1100.0 * length(q + 0.01)));
			slice = mix(WOOD * 0.6, slice, smoothstep(BUTTON - 0.004, BUTTON - 0.008, length(q)));
			slice = mix(slice, vec3(0.17, 0.09, 0.05), smoothstep(px, -px, mark(q, side < 0.0)));
			color.rgb = mix(color.rgb, slice, smoothstep(px, -px, length(q) - BUTTON));
		}
	}
}
