#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Step 3: blur the bright parts to the left and right.
#include "blur.glsl"

#pragma se target scale=0.0625
#pragma se input "bright.frag" filter=linear
uniform sampler2D bright;

uniform vec2 resolution; // size of this pass's picture in pixels

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	gl_FragColor = vec4(blur(bright, uv, vec2(1.0, 0.0), resolution), 1.0);
}
