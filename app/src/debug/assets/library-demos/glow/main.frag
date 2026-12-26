#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Three lights and their glow, made by the pass in glow.frag.
#pragma se input "scene.frag"
uniform sampler2D scene;
#pragma se input "glow.frag" filter=linear
uniform sampler2D glow;
#include <glow/glow.glsl>

uniform vec2 resolution;

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	gl_FragColor = vec4(texture2D(scene, uv).rgb + 5.0 * glowOf(glow, uv), 1.0);
}
