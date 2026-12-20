#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The second step of the frame: what grow1.frag left, one step on.
#pragma se target scale=0.25 fps=60
#pragma se input "grow1.frag"
uniform sampler2D reef;
#pragma se input "rocks.frag"
uniform sampler2D rocks;

#include "grow.glsl"

void main(void) {
	vec2 next = grow();
	gl_FragColor = vec4(pack(next.x), pack(next.y));
}
