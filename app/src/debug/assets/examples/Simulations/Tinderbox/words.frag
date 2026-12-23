#version 300 es
precision highp float;
precision highp int;

// Every word on the screen, written once: four columns of 32 words, each
// in 256 x 32 pixels, 20 to the height of a capital. A pixel holds how
// far the nearest stroke is, so main.frag can draw it sharp at any size.
// The names of the materials come first, by their numbers.
#pragma se target size=1024x1024
#include "materials.glsl"
#include "labels.glsl"

out vec4 pixel;

const float GAP = 0.25; // between two letters

void main() {
	ivec2 at = ivec2(gl_FragCoord.xy);
	int id = at.x / 256 * 32 + at.y / 32;
	ivec4 text[3] = label(id);
	if (id < EDGE) {
		text = material(id).name;
	}

	// Once to find how wide the word is, once to write it, centred. A
	// letter drawn from afar shows only its width.
	float full = -GAP;
	for (int i = 0; i < 12 && text[i / 4][i % 4] > 0; ++i) {
		full += letter(text[i / 4][i % 4]) + GAP;
	}
	ink = 1.0;
	vec2 p = (vec2(at % ivec2(256, 32)) + 0.5 - vec2(128.0, 8.0)) / 20.0;
	p.x += 0.5 * full;
	for (int i = 0; i < 12 && text[i / 4][i % 4] > 0; ++i) {
		pen = p;
		p.x -= letter(text[i / 4][i % 4]) + GAP;
	}
	pixel = vec4(vec3(1.0 - ink / 0.4), 1.0);
}
