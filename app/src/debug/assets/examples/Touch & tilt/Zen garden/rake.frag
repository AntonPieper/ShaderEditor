#version 300 es
precision highp float;

/// The rake hangs on the finger like a trailer: it is pulled where the
/// finger is and turns by itself. Four pixels remember it:
///   0,0: where it is, as a share of the picture; 0 for none
///   0,1: which way it goes, 0.5 is 0
///   1,0 and 1,1: both as they were a frame ago

#pragma se pass size=2x2
#pragma se input self frame=previous
uniform sampler2D before;
#pragma se input "sand.frag" frame=previous
uniform sampler2D sand; // only its size is asked

#include <pack/pack.glsl>
#include "garden.glsl"

const float HANDLE = 0.05; // from the finger to the rake

uniform vec2 resolution; // 2, 2
uniform int pointerCount; // fingers on the screen, 0..10
uniform vec3 pointers[10]; // where they are, in pixels of this pass
out vec4 kept;

vec2 remembered(int y) {
	vec4 c = texelFetch(before, ivec2(0, y), 0);
	return vec2(unpack(c.rg), unpack(c.ba));
}

void main() {
	ivec2 pixel = ivec2(gl_FragCoord.xy);
	if (pixel.x == 1) {
		kept = texelFetch(before, ivec2(0, pixel.y), 0);
		return;
	}
	vec2 size = vec2(textureSize(sand, 0));
	size /= min(size.x, size.y);

	vec2 rake = remembered(0) * size;
	vec2 way = 2.0 * remembered(1) - 1.0;
	vec2 finger = pointers[0].xy / resolution * size;
	if (pointerCount == 0) {
		rake = vec2(0.0);
	} else if (rake.x <= 0.0) {
		rake = finger; // put down, and it goes nowhere yet
		way = vec2(0.0);
	} else {
		vec2 pull = finger - rake;
		if (length(pull) > HANDLE) {
			way = normalize(pull);
			rake = finger - HANDLE * way;
		}
	}
	vec2 keep = pixel.y == 0 ? rake / size : 0.5 + 0.5 * way;
	kept = vec4(pack(keep.x), pack(keep.y));
}
