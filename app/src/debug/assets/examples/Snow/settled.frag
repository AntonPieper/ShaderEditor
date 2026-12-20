#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// How much snow lies, 0..1 in red, at an eighth of the size: it grows
// for minutes, and a finger takes it away.
#pragma se target scale=0.125 fps=15
#pragma se input "settled.frag" frame=previous
uniform sampler2D before;

#include "view.glsl"

uniform vec2 resolution; // size of this pass's picture in pixels
uniform int frame; // how often this pass was drawn; 0 after a turn, too
uniform vec2 offset; // home screen page, x 0..1 from first to last
uniform vec3 gravity; // m/s^2 along the phone's axes; 0 without a sensor
uniform int pointerCount; // fingers on the screen now, 0..10
uniform vec3 pointers[10]; // x, y in pixels of this picture, and pressure

const int EVERY = 12; // draws for one more flake, of 255: 3 min in all

void main(void) {
	float lies = texture2D(before, gl_FragCoord.xy / resolution).r;
	lies += mod(float(frame), float(EVERY)) < 0.5 ? 1.0 / 255.0 : 0.0;
	// It has been snowing for a while already.
	lies = frame == 0 ? 0.7 : lies;

	// The snow lies on the near trees, so the finger is taken to where
	// it points among them.
	float view = lean(resolution, offset, gravity);
	for (int i = 0; i < 10; ++i) {
		if (i >= pointerCount) {
			break;
		}
		vec2 finger = shifted(pointers[i].xy / resolution, view, 1.0) * resolution;
		float d = distance(gl_FragCoord.xy, finger) / min(resolution.x, resolution.y);
		lies = min(lies, smoothstep(0.05, 0.11, d));
	}
	gl_FragColor = vec4(lies, 0.0, 0.0, 1.0);
}
