#version 300 es
precision highp float;
precision highp int;

// The materials as a picture that every pass can look into: a column for
// each, a row for each four numbers. It reads nothing that changes, so
// the app draws it once. table.glsl reads it.
#pragma se target size=64x7
#include "materials.glsl"

out vec4 pixel;

void main() {
	Material m = material(int(gl_FragCoord.x));
	switch (int(gl_FragCoord.y)) {
	case 0: pixel = vec4(m.colour, m.glow); break;
	case 1: pixel = vec4(float(m.kind) / 3.0, m.density / 255.0, m.runny, 0.0); break;
	case 2: pixel = vec4(m.conduct, m.capacity / 8.0, m.wire, m.spread); break;
	case 3: pixel = vec4(m.hotAt / 4080.0, float(m.hotTo) / 255.0, m.coldAt / 4080.0, float(m.coldTo) / 255.0); break;
	case 4: pixel = vec4(m.burnAt / 4080.0, sqrt(m.fade), m.flame / 4080.0, float(m.ashes) / 255.0); break;
	case 5: pixel = vec4(m.strength, float(m.shards) / 255.0, m.corrode, sqrt(m.push)); break;
	default: pixel = vec4(m.start / 4080.0, 0.0, 0.0, 0.0);
	}
}
