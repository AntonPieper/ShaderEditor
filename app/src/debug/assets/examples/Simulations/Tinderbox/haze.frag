#version 300 es
precision highp float;
precision highp int;

// Steam, smoke, flames and the other gases, a pixel for 4 x 4 cells: main.frag
// shows them as a haze and not as dots.
#pragma se target scale=0.05 fps=60

#pragma se input "haze.frag" frame=previous
uniform sampler2D haze;
#pragma se input "matter.frag"
uniform sampler2D matter;
#pragma se input "table.frag"
uniform sampler2D table;

#include "cell.glsl"
#include "materials.glsl"
#include "table.glsl"

out vec4 pixel;

void main() {
	vec2 size = vec2(textureSize(haze, 0)), cells = vec2(textureSize(matter, 0));
	vec4 sum = vec4(0.0);
	for (int i = 0; i < 16; ++i) {
		vec2 part = (vec2(i & 3, i >> 2) + 0.5) / 4.0;
		int id = unpack(texelFetch(matter, ivec2((floor(gl_FragCoord.xy) + part) / size * cells), 0)).id;
		if (isHaze(id) || id == FIRE) {
			sum += vec4(about(id, LOOK).rgb, 1.0) / 16.0;
		}
	}
	pixel = mix(texelFetch(haze, ivec2(gl_FragCoord.xy), 0), sum, 0.25);
}
