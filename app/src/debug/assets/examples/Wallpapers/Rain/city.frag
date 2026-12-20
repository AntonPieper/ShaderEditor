#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The street behind the window. Lamps out of focus are discs, not
// points; discs this soft need a quarter of the size and few frames.
#pragma se target scale=0.25 fps=15

#include "../../lib/noise.glsl"

uniform vec2 resolution; // size of this pass's picture in pixels
uniform float time; // seconds since load

#define LAMPS 26
#define CARS 6

// A lamp out of focus: an even disc, a little brighter at its rim.
float disc(vec2 p, vec2 c, float r) {
	float d = distance(p, c) / r;
	return (0.7 + 0.3 * d * d) * (1.0 - smoothstep(0.94, 1.06, d));
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = gl_FragCoord.xy / unit;
	vec2 size = resolution / unit;
	// The street lies a little below the middle, above the dock.
	float street = 0.36 * size.y;
	float up = (p.y - street) / size.y;

	// Night sky, and the glow of the town over the street.
	vec3 color = mix(vec3(0.034, 0.050, 0.088), vec3(0.020, 0.030, 0.060), clamp(up * 2.0, 0.0, 1.0));
	color += vec3(0.16, 0.075, 0.035) * exp(-abs(up) * (up > 0.0 ? 9.0 : 14.0));

	// Windows and street lamps: many near the street, few above.
	for (int i = 0; i < LAMPS; ++i) {
		float k = float(i);
		vec2 h = vec2(hash21(vec2(k, 3.0)), hash21(vec2(k, 8.0)));
		float r = mix(0.022, 0.075, hash21(vec2(k, 5.0)));
		vec2 c = vec2((k + h.x) / float(LAMPS) * size.x, street + 0.36 * size.y * h.y * h.y);
		float kind = hash21(vec2(k, 11.0));
		vec3 tint = kind < 0.6 ? vec3(1.0, 0.50, 0.14) : kind < 0.85 ? vec3(0.95, 0.8, 0.6) : vec3(0.2, 0.65, 0.62);
		color += 0.75 * tint * disc(p, c, r) * mix(1.0, 0.3, h.y);
	}

	// Cars: white lights come, red ones go, on either side of the road.
	for (int i = 0; i < CARS; ++i) {
		float k = float(i);
		float away = mod(k, 2.0);
		float lap = fract(mod(time, 3600.0) * floor(60.0 + 60.0 * hash21(vec2(k, 21.0))) / 3600.0 + k / float(CARS));
		float x = (away > 0.5 ? lap : 1.0 - lap) * (size.x + 0.4) - 0.2;
		vec3 tint = away > 0.5 ? vec3(0.95, 0.10, 0.06) : vec3(0.95, 0.88, 0.72);
		vec2 c = vec2(x, street - 0.05 - 0.07 * away);
		color += 0.4 * tint * (disc(p, c, 0.045) + disc(p, c + vec2(0.07, 0.0), 0.045));
		// Its light on the wet road.
		vec2 d = p - c - vec2(0.035, -0.16);
		color += 0.10 * tint * exp(-d.x * d.x / 0.004 - d.y * d.y / 0.014);
	}
	gl_FragColor = vec4(color, 1.0);
}
