#version 300 es
precision highp float;

/// Each fish leaves one soft dot on a coarse map. The dots add up, and so
/// the map says how full the water is anywhere: no fish has to be compared
/// with any other.

#pragma se draw points vertices=1024 blend=add
#pragma se input "swim.frag" output=fish
uniform highp sampler2D fish;

#include "shoal.glsl"

uniform vec2 resolution; // size of the map in pixels
out vec2 speed;

void main() {
	vec4 me = texelFetch(fish, pixelOf(gl_VertexID), 0);
	vec2 size = resolution / min(resolution.x, resolution.y);
	gl_Position = vec4(2.0 * me.xy / size - 1.0, 0.0, 1.0);
	gl_PointSize = 2.0 * FEEL * min(resolution.x, resolution.y);
	speed = me.zw;
}
