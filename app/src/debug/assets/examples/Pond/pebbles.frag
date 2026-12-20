#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The ground of the pond: pebbles in three sizes, the small ones below.
// Drawn once, and kept by ground.frag.

#include "../lib/noise.glsl"

uniform vec2 resolution; // size of this pass's picture in pixels

// Most stones are slate; a few are sand, rust or nearly white.
vec3 tone(float h) {
	vec3 slate = mix(vec3(0.10, 0.14, 0.16), vec3(0.23, 0.28, 0.29), fract(h * 7.0));
	return h < 0.72 ? slate : h < 0.88 ? vec3(0.36, 0.31, 0.23) : h < 0.95 ? vec3(0.33, 0.18, 0.12) : vec3(0.52, 0.53, 0.50);
}

// Stones in cells of size `cell`, each over the ones drawn before.
void stones(inout vec3 color, vec2 p, float cell, float share) {
	vec2 id = floor(p / cell);
	for (int y = -1; y <= 1; ++y) {
		for (int x = -1; x <= 1; ++x) {
			vec2 c = id + vec2(float(x), float(y));
			if (hash21(c + cell * 900.0) > share) {
				continue;
			}
			vec2 h = vec2(hash21(c + 11.0), hash21(c + 23.0));
			vec2 d = p / cell - c - 0.2 - 0.6 * h;
			// An ellipse turned by any angle, its outline a little uneven.
			float a = 6.28 * hash21(c + 31.0);
			vec2 r = vec2(0.62, 0.62 * mix(0.6, 0.9, h.x)) * mix(0.75, 1.1, h.y);
			mat2 turn = mat2(cos(a), -sin(a), sin(a), cos(a));
			vec2 q = turn * d / r;
			q *= 1.0 + 0.06 * sin(3.0 * atan(q.y, q.x + 1e-5) + 9.0 * h.x);
			vec2 shadow = turn * (d + vec2(-0.07, 0.12)) / r;
			color *= mix(0.25, 1.0, smoothstep(0.75, 1.25, length(shadow)));
			float l = length(q);
			if (l > 1.0) {
				continue;
			}
			// Round at the rim and flat on top, lit from the upper left.
			vec2 n = d / length(d + 1e-5) * l * l * l;
			float light = 0.75 + 0.45 * dot(n, vec2(-0.5, 0.75));
			float grain = 0.86 + 0.28 * valueNoise(p * 60.0 + c) * valueNoise(p * 170.0);
			vec3 stone = tone(hash21(c + 47.0)) * light * grain;
			color = mix(color, stone, smoothstep(1.0, 1.0 - 0.012 / cell, l));
		}
	}
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = gl_FragCoord.xy / unit;
	vec2 uv = gl_FragCoord.xy / resolution;
	vec3 color = vec3(0.04, 0.05, 0.05);
	stones(color, p, 0.07, 1.0);
	stones(color, p + 3.0, 0.15, 0.75);
	stones(color, p + 7.0, 0.30, 0.4);

	// Deeper water takes the light, red first: the pond is shallow in
	// the upper middle and falls away to the edges.
	vec2 d = (uv - vec2(0.45, 0.62)) * vec2(1.0, 1.25);
	float depth = smoothstep(0.1, 0.85, length(d));
	color *= mix(vec3(1.35, 1.4, 1.3), vec3(0.10, 0.22, 0.26), depth);
	gl_FragColor = vec4(color, 1.0);
}
