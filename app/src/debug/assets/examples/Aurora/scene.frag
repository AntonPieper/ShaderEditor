#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// What never moves: the stars, and in alpha the land, 1 where it hides the
// sky. It reads nothing but `resolution`, so one drawing is enough for good.

#include "../lib/noise.glsl"
#include "shore.glsl"

uniform vec2 resolution; // size of this pass's picture in pixels

// Height of the ridge at x: big shoulders, crags, then the tips of trees.
float ridge(float x) {
	return 0.17 * valueNoise(vec2(2.1 * x + 9.3, 1.0)) + 0.05 * valueNoise(vec2(7.0 * x, 4.0))
		+ 0.012 * valueNoise(vec2(60.0 * x + 50.0, 8.0));
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	float top = 0.5 * resolution.y / unit;
	float px = 1.0 / unit;
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / unit;
	p.y -= SHORE * top; // 0 at the water
	float up = gl_FragCoord.y / resolution.y;

	vec3 color = mix(vec3(0.016, 0.040, 0.062), vec3(0.005, 0.009, 0.026), smoothstep(0.2, 0.8, up));
	vec2 sky = 24.0 * p;
	vec2 cell = floor(sky);
	vec2 at = 0.15 + 0.7 * vec2(hash21(cell + 31.7), hash21(cell + 57.3));
	float rank = hash21(cell + 400.0) / 0.12; // one cell in eight has a star
	float star = rank < 1.0 ? 0.15 + 0.75 * rank * rank * rank * rank : 0.0;
	color += star * (1.0 - smoothstep(0.0, 0.07, distance(fract(sky), at))) * vec3(0.8, 0.9, 1.0);

	// The ridge is lower on a wide screen, which has less height to give.
	float land = 1.0 - smoothstep(-px, px, p.y - 0.02 - (0.4 + 0.54 * top) * ridge(p.x));
	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0;
	gl_FragColor = vec4(color, land);
}
