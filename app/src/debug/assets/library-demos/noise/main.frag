#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// An evening: clouds from fbm, four octaves of smooth noise, with stars behind
// them and leaves falling past.
#include <noise/noise.glsl>
uniform vec2 resolution;
uniform float time;

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 at = gl_FragCoord.xy / unit;
	vec2 p = 4.0 * at;
	float clouds = smoothstep(0.35, 0.8, fbm(p + vec2(0.1 * time, fbm(p + 0.06 * time))));
	vec3 color = mix(vec3(0.05, 0.09, 0.22), vec3(0.45, 0.45, 0.6), clouds);

	// A star in some cells: where and how bright from hash24, its twinkle
	// from hash31, a number for each cell and second.
	vec2 cell = floor(14.0 * at);
	vec4 star = hash24(cell);
	float twinkle = mix(hash31(vec3(cell, floor(time))), hash31(vec3(cell, floor(time) + 1.0)), fract(time));
	float far = length(fract(14.0 * at) - 0.2 - 0.6 * star.xy);
	color += step(0.6, star.z) * (1.0 - smoothstep(0.0, 0.12, far)) * (0.4 + 0.6 * twinkle) * (1.0 - clouds);

	// Leaves: hash14 gives each its place, height, speed and size, hash11 its
	// colour.
	for (int i = 1; i <= 9; ++i) {
		vec4 leaf = hash14(float(i) + 0.5); // not the numbers of a star
		vec2 pos = vec2(leaf.x * resolution.x / unit + 0.05 * sin(0.7 * time + 6.28 * leaf.y),
			fract(leaf.y - (0.02 + 0.03 * leaf.z) * time) * (resolution.y / unit + 0.1) - 0.05);
		float size = 0.02 + 0.02 * leaf.w;
		color = mix(color, mix(vec3(0.95, 0.6, 0.15), vec3(0.7, 0.2, 0.1), hash11(float(i))),
			1.0 - smoothstep(0.7 * size, size, length((at - pos) * vec2(1.0, 1.8))));
	}
	gl_FragColor = vec4(color, 1.0);
}
