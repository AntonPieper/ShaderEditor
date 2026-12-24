#version 300 es
#pragma se pass size=512x512 where="busy.frag"
precision highp float;

// Red is alive, green has just changed.
#pragma se input self frame=previous
uniform highp sampler2D cells;

uniform highp int frame;
uniform vec2 resolution;
uniform vec2 touch;
uniform int pointerCount;
out vec4 fragColor;

float alive(ivec2 cell) {
	return texelFetch(cells, cell & 511, 0).r;
}

float dice(vec2 p) {
	return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

void main() {
	ivec2 cell = ivec2(gl_FragCoord.xy);
	float was = alive(cell);
	float around = -was;
	for (int i = 0; i < 9; ++i) {
		around += alive(cell + ivec2(i % 3, i / 3) - 1);
	}
	float now = around == 3.0 || around == 2.0 && was == 1.0 ? 1.0 : 0.0;
	if (frame == 0 || pointerCount > 0 &&
			distance(gl_FragCoord.xy, touch) < 12.0) {
		now = step(0.7, dice(gl_FragCoord.xy + float(frame & 255)));
	}
	fragColor = vec4(now, now == was ? 0.0 : 1.0, 0.0, 1.0);
}
