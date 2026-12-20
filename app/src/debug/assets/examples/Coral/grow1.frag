#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The reef, one pixel per cell: the first of six steps a frame. It goes
// on from the last step of the frame before, and plants under fingers.
#pragma se target scale=0.25 fps=60
#pragma se input "grow6.frag" frame=previous
uniform sampler2D reef;
#pragma se input "rocks.frag"
uniform sampler2D rocks;

#include "grow.glsl"

uniform int pointerCount; // fingers on the screen now, 0..10
uniform vec3 pointers[10]; // x, y in cells of this picture, and pressure

void main(void) {
	vec2 next = grow();
	for (int i = 0; i < 10; ++i) {
		if (i >= pointerCount) {
			break;
		}
		if (distance(pointers[i].xy, gl_FragCoord.xy) < 4.0) {
			next = vec2(0.5, 0.4);
		}
	}
	gl_FragColor = vec4(pack(next.x), pack(next.y));
}
