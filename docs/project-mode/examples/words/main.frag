#version 300 es
precision highp float;
precision highp int;

// Buttons with words from words.txt. A finger anywhere folds the toolbox.
#pragma se input "words.txt" filter=linear
uniform sampler2D words;
#include "words.glsl"

uniform vec2 resolution;
uniform int pointerCount;
out vec4 pixel;

const int SCORE = 0, SAVE = 1, OPEN = 2, TOOLS = 3, WATER = 4, SAND = 5, LARGER = 6, ERASE = 7; // lines of words.txt

void main() {
	vec2 screen = resolution * 400.0 / min(resolution.x, resolution.y); // in units, 400 on the short side
	vec2 p = gl_FragCoord.xy / resolution * screen;
	bool folded = pointerCount > 0;
	float y = folded ? -150.0 : 0.0;

	vec3 c = mix(vec3(0.10, 0.13, 0.18), vec3(0.05, 0.06, 0.10), p.y / screen.y);
	float ring = abs(distance(p, vec2(200.0, 0.55 * screen.y)) - 52.0);
	c += vec3(1.0, 0.8, 0.4) * smoothstep(3.0, 1.0, ring);

	vec4 boxes[8] = vec4[](
		vec4(12, y + 158.0, 180, 44), vec4(12, y + 104.0, 184, 44), vec4(204, y + 104.0, 184, 44),
		vec4(12, y + 54.0, 184, 44), vec4(204, y + 54.0, 184, 44), vec4(208, y + 158.0, 180, 44),
		vec4(12, screen.y - 60.0, 184, 48), vec4(204, screen.y - 60.0, 184, 48));
	int lines[8] = int[](TOOLS, WATER, SAND, LARGER, ERASE, SCORE, SAVE, OPEN);
	for (int i = 0; i < 8; ++i) {
		vec4 b = boxes[i];
		vec2 d = abs(p - b.xy - 0.5 * b.zw) - 0.5 * b.zw + 10.0;
		float away = length(max(d, 0.0)) - 10.0;
		bool on = i == 2 || i == 5;
		c = mix(c, on ? vec3(0.95, 0.72, 0.30) : vec3(0.20, 0.25, 0.33), clamp(0.5 - away, 0.0, 1.0) * step(away, 0.5));
		// Every pixel asks every word: fwidth wants the same path in all.
		vec2 q = (p - b.xy - vec2(12.0, 9.0)) / 26.0;
		float ink = word(lines[i], q);
		vec2 behind = q - vec2(wordWidth(lines[i]) + 0.3, 0.0);
		if (i == 5) ink = max(ink, number(folded ? 375 : 500, behind));
		if (i == 7) ink = max(ink, number(1, behind));
		c = mix(c, on ? vec3(0.08) : vec3(0.93), ink);
	}
	pixel = vec4(c, 1.0);
}
