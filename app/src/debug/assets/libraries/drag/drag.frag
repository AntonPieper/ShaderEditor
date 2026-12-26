#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// Remembers how far fingers have dragged; drag.glsl reads it.

#pragma se pass size=6x1
#pragma se input self frame=previous
uniform sampler2D self;
#include "dragging.glsl"

void main(void) {
	gl_FragColor = dragging(self, vec2(0.0), vec2(1.0), vec2(-100.0), vec2(100.0), 0.8);
}
