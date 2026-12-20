#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The heat of the fire, 0..1 in red. A pixel takes the heat of one a
// little below it in the picture before, and loses some: that is all.
// Which one, and how much it loses, is left to chance, and that makes
// the tongues. One step a draw: fps= is the speed of the fire.
#pragma se target scale=0.1 fps=15 initial="first.frag"
#pragma se input "fire.frag" frame=previous
uniform sampler2D before;

#include "../lib/noise.glsl"

uniform vec2 resolution; // size of this picture in its large pixels
uniform float time; // seconds since load
uniform int pointerCount; // fingers on the screen now, 0..10
uniform vec3 pointers[10]; // x, y in pixels of this picture, and pressure

const float FLAME = 1.0; // height of the flames
const float WIDTH = 0.13; // half the width of the fire, in screen widths

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 cell = floor(gl_FragCoord.xy);
	vec2 hearth = vec2(0.5 * resolution.x, 0.27 * resolution.y);
	vec2 p = (cell - hearth) / unit;
	float t = mod(time, 600.0);

	// Gusts as wide as a tongue push it aside, chance frays its rim.
	float chance = hash21(cell + 91.0 * fract(t * 0.317));
	float gust = valueNoise(vec2(p.x * 9.0, p.y * 5.0 - 1.8 * t)) - 0.5;
	float aside = floor(gust * 2.4 + 0.5 + 0.9 * (chance - 0.5));
	// One row up or two, by chance: always two, and the odd rows would
	// burn apart from the even ones.
	float rise = 1.0 + step(0.3, hash21(cell.yx + 57.0 * fract(t * 0.713)));
	float heat = texture2D(before, (gl_FragCoord.xy - vec2(aside, rise)) / resolution).r;
	// Away from the middle the air is cold: so the fire comes to a point.
	float cold = 0.066 + 0.07 * p.x * p.x / (WIDTH * WIDTH) + 0.10 * max(p.y - 0.25, 0.0);
	heat -= cold / FLAME * (0.6 + 0.6 * chance) * (0.25 + 1.1 * valueNoise(vec2(p.x * 22.0 + 40.0, p.y * 5.0 - 2.0 * t)));

	// The embers: always hot, in the middle more than at the sides.
	if (p.y >= 0.0 && p.y < 0.03) {
		float bed = 1.0 - pow(abs(p.x) / WIDTH, 2.0);
		heat = max(heat, bed * (0.65 + 0.5 * valueNoise(vec2(p.x * 20.0, t * 3.0))));
	}
	for (int i = 0; i < 10; ++i) {
		if (i >= pointerCount) {
			break;
		}
		heat = max(heat, 1.0 - distance(gl_FragCoord.xy, pointers[i].xy) / (0.06 * unit));
	}
	gl_FragColor = vec4(heat, 0.0, 0.0, 1.0);
}
