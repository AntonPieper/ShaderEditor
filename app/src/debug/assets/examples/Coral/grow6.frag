#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The sixth step of the frame: what grow5.frag left, one step on.
// It is the one that is drawn, and starts as what seed.frag plants.
#pragma se target scale=0.25 fps=60 initial="seed.frag"
#pragma se input "grow5.frag"
uniform sampler2D reef;
#pragma se input "rocks.frag"
uniform sampler2D rocks;

#include "grow.glsl"

void main(void) {
	vec2 next = grow();
	gl_FragColor = vec4(pack(next.x), pack(next.y));
}
