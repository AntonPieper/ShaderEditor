#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// A camp at night in pixels, nearly for free. Three passes, each a
// tenth of the screen wide and high, so a hundredth of its pixels, 15
// times a second:
// 1. camp.frag, the place, which never changes;
// 2. fire.frag, the heat, which rises, cools and breaks up;
// 3. this file, the light of 2 on 1, and the sparks.
// Poke the fire with a finger. Change first: scale= in all three files
// (smaller, larger pixels) and FLAME.
#pragma se target scale=0.1 fps=15 present=nearest
#pragma se input "camp.frag"
uniform sampler2D camp;
#pragma se input "fire.frag"
uniform sampler2D fire;

#include "../lib/noise.glsl"

uniform vec2 resolution; // size of this picture in its large pixels
uniform float time; // seconds since load

#define SPARKS 9

// The colours of the fire from cool to hot, few and flat.
vec3 flame(float heat) {
	return heat < 0.16 ? vec3(0.35, 0.07, 0.06) : heat < 0.32 ? vec3(0.68, 0.15, 0.07) :
		heat < 0.50 ? vec3(0.92, 0.36, 0.09) : heat < 0.72 ? vec3(0.99, 0.65, 0.20) : vec3(1.0, 0.90, 0.58);
}

// 0..1 in an order that spreads evenly over 4 x 4 pixels (Bayer, 1973):
// it turns a smooth light into steps that still look smooth from afar.
float dither(vec2 p) {
	vec2 a = mod(p, 2.0);
	vec2 b = mod(floor(p / 2.0), 2.0);
	float fine = mod(2.0 * a.x + 3.0 * a.y, 4.0);
	float coarse = mod(2.0 * b.x + 3.0 * b.y, 4.0);
	return (4.0 * fine + coarse + 0.5) / 16.0;
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 cell = floor(gl_FragCoord.xy);
	vec2 hearth = vec2(0.5 * resolution.x, 0.27 * resolution.y);
	vec2 p = (cell - hearth) / unit;
	vec2 uv = gl_FragCoord.xy / resolution;

	// The light of the fire breathes slowly and flickers a little.
	float glow = 0.82 + 0.12 * sin(2.0 * mod(time, 62.831853)) + 0.12 * hash21(vec2(floor(mod(time, 600.0) * 7.0), 3.0));
	float near = glow / (1.0 + 13.0 * dot(p * vec2(0.9, 1.15), p * vec2(0.9, 1.15)));
	near = floor(near * 7.0 + dither(cell)) / 7.0;

	// Alpha of the camp says how much of this light a thing takes.
	vec4 place = texture2D(camp, uv);
	vec3 color = place.rgb + place.a * near * vec3(0.95, 0.40, 0.14);

	// Sparks rise, sway and go out, each on a way of its own.
	for (int i = 0; i < SPARKS; ++i) {
		float k = float(i);
		float s = mod(time, 3600.0) * (720.0 + 60.0 * k) / 3600.0 + hash21(vec2(k, 1.0));
		float life = fract(s);
		float h = hash21(vec2(k, mod(floor(s), 720.0)));
		vec2 at = vec2(0.16 * (h - 0.5) * (1.0 + 2.0 * life) + 0.03 * sin(9.0 * life + 6.0 * h), 0.12 + (0.4 + 0.5 * h) * life);
		at = floor(hearth + at * unit);
		if (at == cell && life < 0.5 + 0.5 * h) {
			color = mix(vec3(1.0, 0.75, 0.35), vec3(0.6, 0.14, 0.06), life);
		}
	}

	float heat = texture2D(fire, uv).r;
	if (heat > 0.06) {
		color = flame(heat);
	}
	gl_FragColor = vec4(color, 1.0);
}
