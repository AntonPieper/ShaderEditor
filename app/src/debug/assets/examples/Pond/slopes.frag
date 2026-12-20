#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// What the picture needs of the water: red and green, the slope; blue,
// how much it bulges. Once for each cell here, instead of once for each
// of its 144 pixels on the screen. 0.5 stands for zero.
#pragma se target scale=0.083333 fps=30
#pragma se input "waves.frag"
uniform sampler2D water;

#include "height.glsl"

uniform vec2 resolution; // size of this picture: the number of cells

float at(float x, float y) {
	return unpack(texture2D(water, (gl_FragCoord.xy + vec2(x, y)) / resolution).rg);
}

void main(void) {
	float e = at(1.0, 0.0);
	float w = at(-1.0, 0.0);
	float n = at(0.0, 1.0);
	float s = at(0.0, -1.0);
	// The small waves are the ones one sees: four times larger than
	// they are, and the few that are too steep are cut.
	vec3 shape = vec3(e - w, n - s, e + w + n + s - 4.0 * at(0.0, 0.0));
	gl_FragColor = vec4(clamp(0.5 + 2.0 * shape, 0.0, 1.0), 1.0);
}
