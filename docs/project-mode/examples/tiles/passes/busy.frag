#version 300 es
#pragma se pass size="life.frag" scale=0.0625
precision highp float;

// One pixel for each tile of 16x16 cells: red where a cell of it, or one
// beside it, has just changed. Nowhere else can one change next.
#pragma se input "life.frag" frame=previous
uniform highp sampler2D life;

uniform vec2 resolution;
uniform vec2 touch;
uniform int pointerCount;
out vec4 fragColor;

void main() {
	ivec2 first = ivec2(gl_FragCoord.xy) * 16 - 1;
	float changed = 0.0;
	for (int i = 0; i < 18 * 18; ++i) {
		changed = max(changed, texelFetch(life,
				first + ivec2(i % 18, i / 18) & 511, 0).g);
	}
	// The finger sows 12 cells around it.
	if (pointerCount > 0 && distance(gl_FragCoord.xy, touch) < 2.5) {
		changed = 1.0;
	}
	fragColor = vec4(changed, 0.0, 0.0, 1.0);
}
