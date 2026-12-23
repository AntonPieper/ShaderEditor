#version 300 es
precision highp float;
precision highp int;

// The colour of every cell, for the view that is chosen. Alpha is how
// much a cell hides the air behind it.
#pragma se target scale=0.2 fps=60

#pragma se input "matter.frag"
uniform sampler2D matter;
#pragma se input "air.frag"
uniform sampler2D air;
#pragma se input "table.frag"
uniform sampler2D table;
#pragma se input "controls.frag"
uniform sampler2D controls;

#include "cell.glsl"
#include "materials.glsl"
#include "table.glsl"
#include "look.glsl"
#include "air.glsl"
#include "controls.glsl"

out vec4 pixel;

Cell cellAt(ivec2 at) {
	return unpack(texelFetch(matter, clamp(at, ivec2(0), textureSize(matter, 0) - 1), 0));
}

// Cold is blue, 20 degrees dark, fire yellow, lava white.
vec3 thermal(float kelvin) {
	vec3 cold = mix(vec3(0.55, 0.85, 1.0), vec3(0.07, 0.13, 0.26), smoothstep(60.0, 293.0, kelvin));
	float t = clamp((kelvin - 293.0) / 1500.0, 0.0, 1.0);
	t = sqrt(t);
	vec3 hot = vec3(1.25 * t, 1.5 * t * t * t, 0.35 * t * (1.0 - t) + 1.1 * t * t * t * t * t);
	return cold + hot;
}

void main() {
	ivec2 at = ivec2(gl_FragCoord.xy);
	Cell c = cellAt(at);
	bvec2 open = bvec2(isGas(about(cellAt(at + ivec2(0, 1)).id, BODY)), isGas(about(cellAt(at - ivec2(0, 1)).id, BODY)));
	pixel = looks(c, at, open);
	int view = readControls().view;
	if (view == SEES_HEAT) {
		float grey = c.id == AIR || isHaze(c.id) ? 0.0 : 0.05 + 0.2 * dot(min(pixel.rgb, 1.0), vec3(0.3, 0.5, 0.2));
		pixel = vec4(thermal(float(c.heat)) + grey, 1.0);
	} else if (view == SEES_PRESSURE) {
		vec4 here = texelFetch(air, at * textureSize(air, 0) / textureSize(matter, 0), 0);
		float p = here == vec4(0.0) ? 0.0 : pressureOf(here);
		float wind = here == vec4(0.0) ? 0.0 : length(windOf(here));
		float grey = c.id == AIR || isHaze(c.id) ? 0.07 : 0.16 + 0.3 * dot(min(pixel.rgb, 1.0), vec3(0.3, 0.5, 0.2));
		vec3 push = p > 0.0 ? vec3(1.0, 0.42, 0.16) : vec3(0.2, 0.55, 1.0);
		pixel = vec4(grey * vec3(0.8, 1.0, 1.1) + push * min(sqrt(abs(p)), 1.2) + 0.45 * vec3(0.5, 0.9, 0.7) * min(sqrt(wind), 1.2), 1.0);
	} else if (c.id == AIR || isHaze(c.id)) {
		pixel = vec4(0.0);
	}
}
