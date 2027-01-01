// Where the buttons are, the same for the pass that asks them, the one that
// paints and the one that draws them.
#include <buttons/buttons.glsl>
uniform vec2 resolution;
uniform vec2 pictureResolution;
uniform vec4 coveredEdges;

vec2 place(float x) {
	// A pass has the edges in its own pixels.
	return buttonPlace(vec2(x, 0.0), vec2(x == 0.5 ? 0.0 : 0.15, 0.15), pictureResolution,
		coveredEdges * (pictureResolution / resolution).xyxy);
}
Button inkButton() { return roundButton(place(0.0), 0.09, pictureResolution); }
Button widthSlider() { return boxButton(place(0.5), vec2(0.21, 0.07), 0.07, pictureResolution); }
Button wipeButton() { return boxButton(place(1.0), vec2(0.09), 0.03, pictureResolution); }

// Ink 0 to 3.
vec3 inkOf(float i) {
	return 0.62 + 0.38 * cos(6.2832 * (0.25 * i + vec3(0.08, 0.38, 0.68)));
}
// Half the width of the brush.
float brushOf(float slid) { return 0.006 + 0.034 * slid; }
