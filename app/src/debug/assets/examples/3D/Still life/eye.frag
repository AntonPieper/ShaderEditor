#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// Where the eye stands: x how far round, 1 the whole way, without end; y how
/// high, in radians, between the table and nearly straight above.
#pragma se pass size=6x1
#pragma se input self frame=previous
uniform sampler2D self;
#include <drag/dragging.glsl>

void main(void) {
	gl_FragColor = dragging(self, vec2(0.0, 0.5388), vec2(-0.5, -0.912),
		vec2(-100.0, 0.06), vec2(100.0, 1.2), 0.0);
}
