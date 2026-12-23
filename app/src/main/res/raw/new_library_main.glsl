#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

#include "%s.glsl"

uniform vec2 resolution;

void main(void) {
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) /
			min(resolution.x, resolution.y);
	gl_FragColor = vec4(vec3(glow(p, 0.2)), 1.0);
}
