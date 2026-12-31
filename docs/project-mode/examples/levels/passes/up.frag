#version 300 es
#pragma se pass size=512x512 levels=10 order=up
precision highp float;

// Another pass is read by its real levels.
#pragma se input "down.frag"
uniform highp sampler2D down;

// Its own file: the mipLevel drawn just before, here the next smaller one.
#pragma se input self filter=linear
uniform highp sampler2D before;

uniform int mipLevel;
uniform vec2 resolution;
#pragma se output format=rgba16f
out vec4 fragColor;

void main() {
	fragColor = texelFetch(down, ivec2(gl_FragCoord.xy), mipLevel);
	// All but the last mipLevel, which is one pixel.
	if (resolution != vec2(1.0)) {
		fragColor += (1.0 - fragColor.a) *
				texture(before, gl_FragCoord.xy / resolution);
	} else {
		fragColor /= max(fragColor.a, 0.0001);
	}
}
