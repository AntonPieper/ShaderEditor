#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The curtains alone, on black. An aurora is a thin sheet that hangs high
// above the ground along a winding line. Where that line comes near, we see
// the hem high over us; where it runs away, the hem sinks to the horizon.
// So one wavy distance makes the hem, the rays and the bright folds.
#pragma se target scale=0.25 fps=12

#include "../lib/noise.glsl"

uniform vec2 resolution; // size of this pass's picture in pixels
uniform float time; // seconds since load

const vec3 GREEN = vec3(0.10, 0.95, 0.48);
const vec3 VIOLET = vec3(0.42, 0.12, 0.80);
const float SWAY = 1.0; // a whole number: 0 stands still, 2 is twice as fast
const float PERIOD = 1800.0; // seconds until everything repeats

// An angle that turns `n` times, a whole number, in PERIOD. `time` grows for
// days, and sin() of a large number is coarse on a phone.
float turn(float n) {
	return 6.2831853 * fract(n * SWAY * fract(time / PERIOD));
}

// How far away a sheet hangs in the direction `a`, in heights of its hem.
// `seed` tells the sheets apart.
float distant(float a, float seed) {
	return 4.3 + 1.2 * sin(2.6 * a + turn(9.0) + seed)
		+ 1.0 * sin(6.3 * a - turn(14.0) + 2.0 * seed)
		+ 0.45 * sin(14.0 * a + turn(31.0) + 3.0 * seed);
}

// The light of one sheet in a direction: `a` sideways, `rise` up for each 1
// forward.
vec3 sheet(float a, float rise, float seed) {
	float away = distant(a, seed);
	float height = rise * away - 1.0; // over the hem
	// Where the sheet runs away from us we look along it, through more light.
	float along = abs(distant(a + 0.01, seed) - away) / 0.01;
	float deep = 0.55 + 0.11 * along;
	// Rays stand side by side on the sheet and slowly come and go.
	float x = 4.0 * a + 0.7 * away;
	float rays = 0.25 + 1.4 * valueNoise(vec2(11.0 * x + 100.0, 2.0 * sin(turn(20.0)) + 9.0 + seed))
		* valueNoise(vec2(2.7 * x + 40.0, 3.0 * sin(turn(11.0)) + 9.0 + seed));
	// A sharp hem with a glow under it; above, green that fades to violet.
	float up = max(height, 0.0);
	float green = smoothstep(0.0, 0.08, height) * exp(-up / 0.5) + 0.16 * exp(-7.0 * abs(height));
	float violet = smoothstep(0.15, 1.0, height) * exp(-up / 1.1);
	return deep * rays * (green * GREEN + violet * VIOLET);
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	float a = 0.9 * (gl_FragCoord.x - 0.5 * resolution.x) / unit;
	float rise = 0.52 * (2.0 * gl_FragCoord.y / resolution.y - 0.38);

	vec3 light = sheet(a, rise, 0.6);
	// Two more behind it, fainter and lower in the sky.
	light += 0.40 * sheet(a, 1.3 * rise, 3.0);
	light += 0.22 * sheet(a, 1.7 * rise, 5.1);
	// Stored as a root: that leaves more of the 8 bits for the dark parts.
	gl_FragColor = vec4(sqrt(clamp(light, 0.0, 1.0)), 1.0);
}
