#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The sand, one pixel per cell, a fifth of the screen each way: the first
// of four steps a frame. It goes on from the last step of the frame
// before, and adds what the fingers pour.
#pragma se target scale=0.2 fps=60
#pragma se input "fall4.frag" frame=previous
uniform sampler2D grains;

#include "fall.glsl"

void main(void) {
	gl_FragColor = pour(fall(4.0 * mod(float(frame), 10000.0)));
}
