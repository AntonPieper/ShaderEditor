#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// Drag the dot: it stays where you leave it, and coasts when you throw it.
#pragma se input "lib/drag/drag.frag"
uniform sampler2D drag;
#include <drag/drag.glsl>
uniform vec2 resolution;

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	vec2 dot = fract(0.5 + dragged(drag)); // round the screen, not out of it
	float d = length((uv - dot) * resolution) / min(resolution.x, resolution.y);
	gl_FragColor = vec4(mix(vec3(1.0, 0.7, 0.3), vec3(0.08, 0.09, 0.12), smoothstep(0.09, 0.1, d)), 1.0);
}
