#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The first board, drawn once at the start and on every restart: about
// a fifth of the pixels alive. It is drawn at full size and stretched
// over the board, whatever size that has; life.frag reads a cell as
// alive from one half up.
#include "../../lib/noise.glsl"

void main(void) {
	float is = step(0.8, hash21(gl_FragCoord.xy));
	gl_FragColor = vec4(is, is, 0.0, 1.0);
}
