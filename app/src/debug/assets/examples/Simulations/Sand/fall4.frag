#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The fourth step, which is drawn and which the next frame goes on from.
// Before the first frame it is the heap that seed.frag draws.
#pragma se target scale=0.2 fps=60 initial="seed.frag"
#pragma se input "fall3.frag"
uniform sampler2D grains;

#include "fall.glsl"

void main(void) {
	gl_FragColor = fall(4.0 * mod(float(frame), 10000.0) + 3.0);
}
