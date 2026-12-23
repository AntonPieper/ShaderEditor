#version 300 es
#pragma se target size=512x512 levels=10 order=up format=rgba16f
precision highp float;

// Another pass is read by its real levels.
#pragma se input "down.frag"
uniform highp sampler2D down;

// Its own file: the level drawn just before, here the next smaller one.
#pragma se input "up.frag" filter=linear
uniform sampler2D before;

uniform int level;
uniform vec2 resolution;
out vec4 fragColor;

void main() {
	fragColor = texelFetch(down, ivec2(gl_FragCoord.xy), level);
	if (level < 9) {
		fragColor += (1.0 - fragColor.a) *
				texture(before, gl_FragCoord.xy / resolution);
	} else {
		fragColor /= max(fragColor.a, 0.0001);
	}
}
