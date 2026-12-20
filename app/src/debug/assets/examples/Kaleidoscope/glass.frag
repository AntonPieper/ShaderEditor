#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// What lies at the end of the tube: a handful of broken glass, lit from
// behind. Drawn once, small; the mirrors in main.frag show it again and
// again, which is far cheaper than drawing the glass behind each mirror.
#pragma se target size=720x624
#pragma se input "turn.frag"
uniform sampler2D turned; // how far the tube is turned, see there

#include "../lib/noise.glsl"
#include "../lib/pack.glsl"

const int PIECES = 11;
const vec3 BLUE = vec3(0.05, 0.24, 0.62);
const vec3 AMBER = vec3(1.0, 0.5, 0.12);
const vec3 PALE = vec3(0.6, 0.82, 0.86);

uniform vec2 resolution; // size of this picture in pixels

// A piece of broken glass around 0,0: the part of the plane on the inner
// side of four lines. Returns the distance to its edge and, in yz, the
// direction to that edge.
vec3 shard(vec2 p, float seed, float size) {
	vec3 edge = vec3(-1e3, 0.0, 0.0);
	for (int i = 0; i < 4; ++i) {
		float f = float(i);
		float a = 1.5708 * (f + 0.7 * hash21(vec2(seed, f)));
		vec2 n = vec2(cos(a), sin(a));
		float d = dot(p, n) - size * (0.45 + 0.55 * hash21(vec2(f, seed + 7.0)));
		if (d > edge.x) edge = vec3(d, n);
	}
	return edge;
}

void main(void) {
	// The triangle of mirrors: its sides are 1, its middle is at 0,0.
	vec2 q = gl_FragCoord.xy / resolution.x - vec2(0.5, 0.2887);
	float px = 1.0 / resolution.x;

	// Each piece goes round its own circle and turns about itself, by
	// whole numbers of turns, so that a full turn of the tube brings all
	// of them back.
	float turn = 6.2831853 * unpack(texture2D(turned, vec2(0.5)).rg);
	vec3 color = vec3(0.006, 0.008, 0.016);
	for (int i = 0; i < PIECES; ++i) {
		float f = float(i);
		float way = mod(f, 2.0) < 0.5 ? 1.0 : -1.0;
		float a = 2.39996 * f + way * turn * (1.0 + mod(f, 3.0));
		vec2 at = q - 0.5 * sqrt((f + 0.3) / float(PIECES)) * vec2(cos(a), sin(a));
		float size = 0.13 + 0.145 * hash21(vec2(f, 3.0));
		if (dot(at, at) > 4.0 * size * size) continue; // not near this one
		float b = f - way * turn * 2.0;
		at = mat2(cos(b), sin(b), -sin(b), cos(b)) * at;
		vec3 e = shard(at, f, size);
		float inside = smoothstep(px, -px, e.x);

		// Light falls through it, stronger to one side, and gathers at
		// the edges, where the glass is broken and bends it.
		vec3 tint = mod(f, 4.0) < 1.5 ? BLUE : mod(f, 4.0) < 2.5 ? AMBER : PALE * 0.55;
		float through = 0.35 + 3.0 * max(dot(at, vec2(0.43, 0.43)) + 0.06, 0.0);
		float facet = smoothstep(-0.035, -0.029, e.x);
		float glint = max(0.5 + 0.5 * dot(e.yz, vec2(cos(b), sin(b))), 0.0);
		vec3 glass = tint * (through + facet * 1.6 * glint * glint);
		glass += 0.5 * facet * pow(glint, 12.0);
		color = mix(color, color * tint * 1.5 + glass * 0.7, inside);
	}

	color = 1.0 - exp(-1.7 * color);
	gl_FragColor = vec4(color, 1.0);
}
