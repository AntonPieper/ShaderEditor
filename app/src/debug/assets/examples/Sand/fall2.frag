#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The second step of the frame: what fall1.frag left, one step on.
#pragma se target scale=0.2 fps=60
#pragma se input "fall1.frag"
uniform sampler2D grains;

#include "fall.glsl"

void main(void) {
	gl_FragColor = fall(4.0 * mod(float(frame), 10000.0) + 1.0);
}
