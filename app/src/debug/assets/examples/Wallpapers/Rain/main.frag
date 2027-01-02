#version 300 es
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// #water #night #glass #photo

// Rain on a window at night, in three passes:
// 1. city.frag  the street behind the glass, out of focus, at 1/4;
// 2. glass.frag the water and the mist on the glass, at 1/2;
// 3. this file  looks through 2 at 1. Wipe the mist with a finger.
// Change first: Adjust, then RUNNING in glass.frag, LAMPS in city.frag.
#pragma se pass fps=30
#pragma se control "Outside"
#pragma se input "city.frag" filter=linear mipmap=linear
uniform sampler2D city;
#pragma se input "glass.frag" filter=linear
uniform sampler2D glass;

#include <noise/noise.glsl>
#include <photo/photo.glsl>

uniform vec2 resolution; // size of the screen in pixels
out vec4 result;

#pragma se control "Mist colour"
const vec3 MIST = vec3(0.12, 0.15, 0.20);
const float STREET = 0.4; // height of the lamps, 0..1
const float WIDE = 0.28; // how far into the street a drop looks, in widths

// What lies behind the glass at a place of the screen, 0..1. It may be a
// photo of any shape: it fills the screen. `soft`: out of focus by so many
// pixels of the screen; the street is so by itself.
vec3 behind(vec2 uv, float soft) {
	vec2 size = vec2(textureSize(city, 0));
	vec2 at = photoAt(uv * resolution, resolution, size, vec2(0.5));
	return textureLod(city, at, max(log2(soft / photoScale(resolution, size, 0.0)), 0.0)).rgb;
}

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	float unit = min(resolution.x, resolution.y);
	vec4 water = texture(glass, uv);
	// Red and green: where on its drop this pixel lies, -1..1.
	vec2 lens = water.rg * 2.0 - 1.0;
	float drop = smoothstep(0.35, 0.65, water.b);
	float wiped = water.a;

	// Mist scatters: the lamps are paler through it and the dark is grey.
	// Four looks side by side, so that the smaller copies show no squares.
	float soft = unit * mix(0.008, 0.002, wiped);
	vec3 color = vec3(0.0);
	for (int i = 0; i < 4; ++i) {
		vec2 o = vec2(i & 1, i >> 1) * 2.0 - 1.0;
		color += 0.25 * behind(uv + 0.5 * soft * vec2(o.x + 0.5 * o.y, o.y - 0.5 * o.x) / resolution, soft);
	}
	color = mix(color * 0.6 + MIST * (0.35 + 0.3 * uv.y), color, 0.8 * wiped);

	// A drop is a strong lens. It shows the whole street, small and
	// upside down: its top looks down, its bottom up at the lamps.
	vec2 aside = vec2(uv.x, mix(uv.y, STREET, 0.65)) - WIDE * lens * unit / resolution;
	vec3 inside = 1.4 * behind(aside, 0.005 * unit);
	float edge = dot(lens, lens);
	inside *= 1.0 - 0.6 * edge * edge;
	// The sky's light on the upper left shoulder.
	inside += 0.35 * (1.0 - smoothstep(0.0, 0.35, distance(lens, vec2(-0.35, 0.5))));
	color = mix(color, inside, drop);

	// Half a step of 8 bits of noise hides the bands in the gradients.
	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0;
	result = vec4(color, 1.0);
}
