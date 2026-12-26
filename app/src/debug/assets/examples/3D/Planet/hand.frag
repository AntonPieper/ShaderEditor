#version 300 es
precision highp float;

/// How far the planet is turned: a finger takes it along, and it goes on
/// turning when it is let go. x is how far round, 1 the whole way, y how
/// far tipped, 0..1.
#pragma se pass size=6x1
#pragma se input self frame=previous
uniform sampler2D self;
#include <drag/dragging.glsl>
out vec4 kept;

void main() {
	kept = dragging(self, vec2(0.45, 0.62), vec2(-0.45, -0.7),
		vec2(-100.0, 0.0), vec2(100.0, 1.0), 0.833);
}
