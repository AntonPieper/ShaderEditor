#version 300 es
precision highp float;

/// The app asks this one pixel after each tap: what is under the finger?
/// Red says Save, green says Open; the app does the rest.

#pragma se pass size=1x1
#pragma se input "sand.frag"
uniform sampler2D sand; // only its size is asked

#include "garden.glsl"

uniform vec2 resolution; // 1, 1
uniform vec2 touch; // the tap, in pixels of this pass: 0..1
out vec4 answer;

void main() {
	vec2 size = vec2(textureSize(sand, 0));
	vec2 edge = 0.5 * size / min(size.x, size.y);
	vec2 p = (2.0 * touch / resolution - 1.0) * edge;
	float save = step(distance(p, button(-1.0, edge)), BUTTON);
	float open = step(distance(p, button(1.0, edge)), BUTTON);
	answer = vec4(save, open, 0.0, 1.0);
}
