#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// The glow of scene.frag, by the library.
#pragma se pass scale=0.0625 steps=3
#pragma se input "scene.frag" filter=linear
uniform sampler2D scene;
#pragma se input self filter=linear
uniform sampler2D self;
#include <glow/glowing.glsl>

void main(void) {
	gl_FragColor = glowing(scene, self, 0.45, 0.85, 0.45);
}
