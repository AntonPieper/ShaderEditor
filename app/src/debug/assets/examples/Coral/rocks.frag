#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The rocks, on which coral can live. They never move, so they have a
// pass of their own, which the others only read.
// Red and green: how high they are, domes with 1 at the top. Blue: 1 on a
// rock, 0 in the sand. Alpha: how large the branches grow there.
#pragma se target scale=0.25
#include "../lib/pack.glsl"
#include "../lib/noise.glsl"

uniform vec2 resolution; // size of this picture in pixels

// How far a point is from a rock of radius r, in the screen's short side.
float stone(vec2 at, vec2 shape, vec2 centre, float r) {
	return length((at - centre) * shape) - r;
}

// The same for all of them together: below 0 on a rock.
float toRock(vec2 at, vec2 shape) {
	float d = stone(at, shape, vec2(0.36, 0.30), 0.36);
	d = min(d, stone(at, shape, vec2(0.90, 0.53), 0.27));
	d = min(d, stone(at, shape, vec2(0.18, 0.66), 0.20));
	d = min(d, stone(at, shape, vec2(0.92, 0.10), 0.19));
	d = min(d, stone(at, shape, vec2(0.62, 0.79), 0.09));
	// Broken edges.
	return d + 0.10 * (valueNoise(6.0 * at * shape) - 0.5);
}

void main(void) {
	vec2 at = gl_FragCoord.xy / resolution;
	vec2 shape = resolution / min(resolution.x, resolution.y);
	float d = toRock(at, shape);
	float dome = 1.0 - exp(min(d, 0.0) / 0.1);
	float size = 0.45 + 0.55 * valueNoise(1.7 * at * shape + 20.0);
	gl_FragColor = vec4(pack(dome), 1.0 - smoothstep(-0.03, 0.03, d), size);
}
