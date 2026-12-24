#version 300 es
precision highp float;

// A Game of Life that rests: passes/life.frag is drawn only in the tiles
// that passes/busy.frag marks, which are lit here. Touch it to sow more.
#pragma se input "passes/life.frag"
uniform highp sampler2D life;
#pragma se input "passes/busy.frag"
uniform highp sampler2D busy;

uniform vec2 resolution;
out vec4 fragColor;

void main() {
	vec2 uv = gl_FragCoord.xy / max(resolution.x, resolution.y);
	fragColor = vec4(vec3(texture(life, uv).r) +
			vec3(0.0, 0.1, 0.2) * texture(busy, uv).r, 1.0);
}
