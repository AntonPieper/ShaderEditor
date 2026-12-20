#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The smoke, carried along by the flow: red and green hold the white
// smoke of the stick, blue and alpha the coloured smoke of the fingers.
#pragma se target scale=0.5 fps=60 initial="seed.frag"
#pragma se input "smoke.frag" frame=previous filter=linear
uniform sampler2D smoke;
#pragma se input "flow.frag" filter=linear
uniform sampler2D flow;

#include "fluid.glsl"
#include "stick.glsl"

uniform int pointerCount; // fingers on the screen now, 0..10
uniform vec3 pointers[10]; // x, y in pixels of this picture, and pressure

const float THIN = 0.9975; // the share of the smoke that is left after a step

void main(void) {
	vec2 at = gl_FragCoord.xy;
	float unit = min(resolution.x, resolution.y);

	// The flow counts in its own pixels, four of these.
	vec2 v = unpackSigned(texture2D(flow, at / resolution)) * FASTEST * 4.0;
	vec2 s = unpackTwo(texture2D(smoke, (at - v) / resolution)) * THIN;

	// The stick lets out a thin thread, each finger a puff.
	float d = distance(at, EMBER * resolution) / (0.011 * unit);
	s.x = max(s.x, exp(-d * d));
	for (int i = 0; i < 10; ++i) {
		if (i >= pointerCount) {
			break;
		}
		d = distance(at, pointers[i].xy) / (0.05 * unit);
		s.y = min(s.y + 0.025 * exp(-d * d), 1.0);
	}
	gl_FragColor = vec4(pack(s.x), pack(s.y));
}
