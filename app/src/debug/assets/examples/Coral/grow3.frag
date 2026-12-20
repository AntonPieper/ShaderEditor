#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The third step of the frame: what grow2.frag left, one step on.
#pragma se target scale=0.25 fps=60
#pragma se input "grow2.frag"
uniform sampler2D reef;
#pragma se input "rocks.frag"
uniform sampler2D rocks;

#include "grow.glsl"

void main(void) {
	vec2 next = grow();
	gl_FragColor = vec4(pack(next.x), pack(next.y));
}
