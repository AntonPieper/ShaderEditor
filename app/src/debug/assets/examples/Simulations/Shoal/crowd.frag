#version 300 es
precision highp float;

/// One dot of the map, see crowd.vert: full in its middle, nothing at its rim.

#pragma se pass scale=0.06

in vec2 speed;
#pragma se output format=rgba16f
out vec4 sum; // rg: the speeds, b: how many

void main() {
	vec2 q = 2.0 * gl_PointCoord - 1.0;
	float near = max(1.0 - dot(q, q), 0.0);
	near *= near;
	sum = near * near * vec4(speed, 1.0, 0.0);
}
