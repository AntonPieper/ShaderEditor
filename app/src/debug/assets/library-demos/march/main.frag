#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// What march does: solids from a distance function, lit and shaded.
#include <march/march.glsl>

uniform vec2 resolution;
uniform float time;

const vec3 LIGHT = vec3(-0.64, 0.64, 0.42);

float things(vec3 p) {
	float ring = length(vec2(length(p.xz) - 0.7, p.y)) - 0.25;
	float ball = length(p - vec3(0.0, 0.35 + 0.25 * sin(time), 0.0)) - 0.3;
	return min(ring, ball);
}

float ground(vec3 p) {
	return p.y + 0.25;
}

float map(vec3 p) {
	return min(things(p), ground(p));
}

void main(void) {
	float side = min(resolution.x, resolution.y);
	vec3 eye, ray;
	orbit((gl_FragCoord.xy - 0.5 * resolution) / side, vec3(0.0),
		vec2(0.4 * time, 0.5), 4.5, 1.8, eye, ray);
	float t = march(eye, ray, vec2(0.0, 20.0), 1.0 / (1.8 * side));
	vec3 color = vec3(0.05, 0.07, 0.1);
	if (t > 0.0) {
		vec3 at = eye + t * ray, n = normalAt(at, 0.002);
		float sun = max(dot(n, LIGHT), 0.0) * softShadow(at + 0.01 * n, LIGHT, vec2(0.0, 4.0), 0.1);
		vec3 paint = things(at) < ground(at) ? vec3(0.8, 0.3, 0.1) : vec3(0.3);
		vec3 lit = paint * (vec3(1.6, 1.4, 1.1) * sun + vec3(0.2, 0.25, 0.35) * occlusion(at, n, 0.4));
		color = mix(color, sqrt(lit), exp(-0.003 * t * t));
	}
	gl_FragColor = vec4(color, 1.0);
}
