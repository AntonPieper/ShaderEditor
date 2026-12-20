#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The fourth round of the pressure, from what the one before left.
#pragma se target scale=0.125 fps=60 initial="still.frag"
#pragma se input "pressure3.frag"
uniform sampler2D last;

#include "pressure.glsl"

void main(void) {
	float piling = unpackSigned(texture2D(last, gl_FragCoord.xy / resolution)).y;
	gl_FragColor = round4(last, piling);
}
