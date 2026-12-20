#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The finger, in a picture of one pixel: where it was in this frame, for
// the next one to know how far it moved. 0, 0 without a finger.
#pragma se target size=1x1 fps=60
#include "../lib/pack.glsl"

uniform vec2 resolution; // size of this picture: 1, 1
uniform int pointerCount; // fingers on the screen now
uniform vec3 pointers[10]; // x, y in pixels of this picture, so 0..1

void main(void) {
	gl_FragColor = vec4(0.0);
	if (pointerCount > 0) {
		vec2 at = pointers[0].xy / resolution;
		gl_FragColor = vec4(pack(at.x), pack(at.y));
	}
}
