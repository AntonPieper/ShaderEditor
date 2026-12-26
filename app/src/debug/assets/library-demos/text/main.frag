#version 300 es
// The lines of words.txt, in the library's font.
precision highp float;
#include <text/text.glsl>
#pragma se input "lib/text/font.png"
uniform sampler2D font;
#pragma se input "words.txt"
uniform highp usampler2D words;
uniform vec2 resolution;
uniform float time;
out vec4 color;

void main() {
	int lines = lineCount(words);
	// The longest line has 6 letters, each half a line high wide.
	float high = min(resolution.x, resolution.y) / float(lines + 1);
	vec2 corner = 0.5 * resolution + vec2(-1.5, 0.5 * float(lines)) * high;
	vec2 p = (gl_FragCoord.xy - corner) / high;
	int i = int(floor(-p.y - 0.5));
	float white = 0.0;
	if (i >= 0 && i < lines) {
		float seen = step(p.x, 4.0 * mod(time, float(lines) + 2.0) - 4.0 * float(i));
		white = seen * ink(words, i, font, vec2(p.x, p.y + float(i) + 1.5));
	}
	color = vec4(mix(vec3(0.08, 0.09, 0.12), vec3(1.0, 0.8, 0.4), white), 1.0);
}
