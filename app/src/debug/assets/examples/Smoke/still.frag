#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Still air before the first frame: no speed and no pressure. A picture
// starts black, and black unpacks to the lowest number, not to 0.
#pragma se target size=1x1
#include "../lib/pack.glsl"

void main(void) {
	gl_FragColor = packSigned(vec2(0.0));
}
