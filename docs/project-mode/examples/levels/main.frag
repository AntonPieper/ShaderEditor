#version 300 es
precision highp float;

// Every pixel gets the colour of the points near it, however far those are:
// passes/down.frag sums the points up level by level, passes/up.frag goes
// back and fills in what each level left empty.
#pragma se input "passes/up.frag" filter=linear
uniform sampler2D filled;

uniform vec2 resolution;
out vec4 fragColor;

void main() {
	fragColor = vec4(texture(filled, gl_FragCoord.xy / resolution).rgb, 1.0);
}
