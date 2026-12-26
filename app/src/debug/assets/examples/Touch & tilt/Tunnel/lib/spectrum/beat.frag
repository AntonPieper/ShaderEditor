#version 300 es
precision highp float;
precision highp int;

/// r: how loud, g: 1 on a beat and then falling, b: the loudest note of
/// late, a: how many beats there were.

#pragma se pass size=2x1
#pragma se output format=rgba16f
#pragma se input "notes.frag"
uniform highp sampler2D notes;
#pragma se input self frame=previous
uniform highp sampler2D before;
#include "spectrum.glsl"

uniform float timeDelta;
out vec4 color;

void main() {
	color = beatOf(notes, before, int(gl_FragCoord.x), timeDelta);
}
