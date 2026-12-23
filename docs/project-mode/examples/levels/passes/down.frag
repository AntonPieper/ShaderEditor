#version 300 es
// 512 halves down to 1 in 10 levels.
#pragma se target size=512x512 levels=10
precision highp float;

// Its own file: the level drawn just before, as a plain texture.
#pragma se input "down.frag"
uniform highp sampler2D before;

uniform int level;
uniform float time;
#pragma se output format=rgba16f
out vec4 fragColor;

const int POINTS = 24;

void main() {
	ivec2 p = ivec2(gl_FragCoord.xy);
	fragColor = vec4(0.0);
	if (level == 0) {
		for (int i = 0; i < POINTS; ++i) {
			float n = float(i);
			vec2 at = 256.0 + 230.0 * sin(vec2(1.7, 2.3) * n +
					time * vec2(0.11, 0.13) * (1.0 + mod(n, 3.0)));
			if (distance(gl_FragCoord.xy, at) < 5.0) {
				fragColor = vec4(0.5 + 0.5 * cos(n + vec3(0.0, 2.0, 4.0)), 1.0);
			}
		}
		return;
	}
	// Four together, their alpha says how much there is of a colour, 1 at most.
	for (int i = 0; i < 4; ++i) {
		fragColor += texelFetch(before, p * 2 + ivec2(i & 1, i >> 1), 0);
	}
	fragColor /= max(fragColor.a, 1.0);
}
