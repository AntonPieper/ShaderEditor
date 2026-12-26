#version 300 es
// A menu from the lines of menu.txt. Add a line there, or touch one.
precision highp float;

/// #start

#include <text/text.glsl>
#pragma se input "lib/text/font.png"
uniform sampler2D font;
#pragma se input "menu.txt"
uniform highp usampler2D menu;
uniform vec2 resolution, touch;
uniform int pointerCount;
out vec4 color;

void main() {
	// A box for each line, the first on top.
	float box = resolution.y / float(lineCount(menu));
	int i = int((resolution.y - gl_FragCoord.y) / box);
	bool held = pointerCount > 0 && int((resolution.y - touch.y) / box) == i;
	// Letters half a box high, the line in the middle.
	vec2 p = vec2(gl_FragCoord.x, mod(gl_FragCoord.y, box)) / box * 2.0;
	p -= vec2(resolution.x / box - float(lineLength(menu, i)) * 0.25, 0.5);
	float white = ink(menu, i, font, p);
	float edge = step(mod(gl_FragCoord.y, box), 2.0);
	color = vec4(mix(held ? vec3(0.9, 0.5, 0.1) : vec3(0.12), vec3(1.0),
			max(white, edge * 0.3)), 1.0);
}
