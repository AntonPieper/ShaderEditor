#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// How far the finger has pulled the constant off its path, in one pixel.
// It follows the finger and glides back when that lifts, so the picture
// never jumps. Both numbers are kept as 0..1 for -2..2.
#pragma se target size=1x1
#pragma se input "constant.frag" frame=previous
uniform sampler2D before;

#include "../../lib/pack.glsl"
#include "path.glsl"

const float GLIDE = 0.35; // seconds

uniform float time; // seconds since load
uniform int frame; // frames drawn since load
uniform float timeDelta; // seconds the frame before took
uniform vec2 mouse; // last touch, 0..1 of the screen
uniform int pointerCount; // fingers on the screen now, 0..10

void main(void) {
	vec4 was = texture2D(before, vec2(0.5));
	vec2 pull = frame == 0 ? vec2(0.0) : 4.0 * vec2(unpack(was.rg), unpack(was.ba)) - 2.0;
	// The screen is a map of constants: -1.5..0.6 across, -1..1 up.
	vec2 finger = vec2(mix(-1.5, 0.6, mouse.x), mix(-1.0, 1.0, mouse.y));
	vec2 goal = pointerCount > 0 ? finger - path(time) : vec2(0.0);
	pull = mix(goal, pull, exp(-timeDelta / GLIDE));
	gl_FragColor = vec4(pack(pull.x / 4.0 + 0.5), pack(pull.y / 4.0 + 0.5));
}
