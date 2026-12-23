#version 300 es
precision highp float;
precision highp int;

// The light of fire, lava and lamps, a pixel for 4 x 4 cells. Each frame
// it spreads a pixel further and fades, so it lies softly around what
// shines and goes out a moment later.
#pragma se target scale=0.05 fps=60

#pragma se input "light.frag" frame=previous
uniform sampler2D lamp;
#pragma se input "matter.frag"
uniform sampler2D matter;
#pragma se input "table.frag"
uniform sampler2D table;

#include "cell.glsl"
#include "materials.glsl"
#include "table.glsl"
#include "look.glsl"

out vec4 pixel;

void main() {
	vec2 size = vec2(textureSize(lamp, 0)), cells = vec2(textureSize(matter, 0));
	vec3 made = vec3(0.0), old = vec3(0.0);
	for (int i = 0; i < 16; ++i) {
		vec2 part = (vec2(i & 3, i >> 2) + 0.5) / 4.0;
		Cell c = unpack(texelFetch(matter, ivec2((floor(gl_FragCoord.xy) + part) / size * cells), 0));
		made += shine(c, about(c.id, LOOK)) / 16.0;
	}
	for (int i = 0; i < 9; ++i) {
		ivec2 at = ivec2(gl_FragCoord.xy) + ivec2(i % 3, i / 3) - 1;
		old += texelFetch(lamp, clamp(at, ivec2(0), ivec2(size) - 1), 0).rgb / 9.0;
	}
	pixel = vec4(0.3 * made + 0.86 * old, 1.0);
}
