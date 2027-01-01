#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// Remembers where fingers have moved and zoomed to; look.glsl reads it.

#pragma se pass size=14x1
#pragma se input self frame=previous
uniform sampler2D self;
#include "looking.glsl"

void main(void) {
	gl_FragColor = looking(self, vec2(0.0), 1.0, 0.25, 64.0);
}
