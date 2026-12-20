#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The first round of the pressure: it measures how much air piles up at
// each pixel and starts from the pressure of the frame before.
#pragma se target scale=0.125 fps=60
#pragma se input "pressure4.frag" frame=previous
uniform sampler2D last;
#pragma se input "push.frag"
uniform sampler2D push;

#include "pressure.glsl"

void main(void) {
	vec2 px = 1.0 / resolution;
	vec2 at = gl_FragCoord.xy * px;
	float piling = 0.5 * (unpackSigned(texture2D(push, at + vec2(px.x, 0.0))).x -
		unpackSigned(texture2D(push, at - vec2(px.x, 0.0))).x +
		unpackSigned(texture2D(push, at + vec2(0.0, px.y))).y -
		unpackSigned(texture2D(push, at - vec2(0.0, px.y))).y);
	gl_FragColor = round4(last, piling);
}
