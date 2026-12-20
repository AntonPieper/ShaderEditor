#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Step 4: blur the result of blur-x.frag up and down. Now it is round.
#include "blur.glsl"

#pragma se target scale=0.0625
#pragma se input "blur-x.frag" filter=linear
uniform sampler2D blurred;

uniform vec2 resolution; // size of this pass's picture in pixels

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	gl_FragColor = vec4(blur(blurred, uv, vec2(0.0, 1.0), resolution), 1.0);
}
