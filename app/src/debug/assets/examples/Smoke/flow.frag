#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The flow: the pushed air, turned aside by the pressure. This is what
// makes it a fluid. Without this pass, smoke would only be shoved along;
// with it, it curls.
#pragma se target scale=0.125 fps=60 initial="still.frag"
#pragma se input "push.frag"
uniform sampler2D push;
#pragma se input "pressure4.frag"
uniform sampler2D pressed;

#include "fluid.glsl"

void main(void) {
	vec2 px = 1.0 / resolution;
	vec2 at = gl_FragCoord.xy * px;
	vec2 slope = 0.5 * vec2(
		unpackSigned(texture2D(pressed, at + vec2(px.x, 0.0))).x -
			unpackSigned(texture2D(pressed, at - vec2(px.x, 0.0))).x,
		unpackSigned(texture2D(pressed, at + vec2(0.0, px.y))).x -
			unpackSigned(texture2D(pressed, at - vec2(0.0, px.y))).x);
	vec2 v = unpackSigned(texture2D(push, at)) * FASTEST - slope * PRESSURE;
	gl_FragColor = packSigned(v / FASTEST);
}
