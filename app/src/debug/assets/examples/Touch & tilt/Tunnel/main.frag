#version 300 es
precision highp float;

/// A flight through the music.
///
/// The walls are the sound of the last seconds: at the bottom the bass, up
/// both sides higher and higher. What sounds now comes out of the light in
/// the middle and flies past you. A drum is a ring, a held note a rail, a
/// tune a rail that bends.
/// It hears what the phone plays, from any app. The include in History.frag
/// says so, and what to write there for the microphone.
/// Change first: SPEED, TWIST and the two colours.
///
/// #visualizer #3D

// The walls are soft: fewer pixels look the same and cost half as much.
#pragma se pass scale=0.7 present=linear
#pragma se input "History.frag" filter=linear
uniform sampler2D history;
#pragma se input "hint.txt" as=text
uniform highp usampler2D hint;
#pragma se input "lib/text/font.png"
uniform sampler2D font;
#include <spectrum/tones.glsl>
#include <text/text.glsl>

#pragma se control min=0.2 max=1.0
const float SPEED = 0.55; // seconds of sound in a tunnel's width of way
#pragma se control min=0.0 max=0.6
const float TWIST = 0.12; // how far the tunnel turns on that way
#pragma se control
const vec3 LOW_COLOR = vec3(1.0, 0.26, 0.10); // of the bass
#pragma se control
const vec3 HIGH_COLOR = vec3(0.20, 0.55, 1.0); // of the high notes

const float FAR = 6.0; // where the sound comes in

uniform vec2 resolution;
uniform float time;
out vec4 color;

/// The words of hint.txt in the middle of the screen, 0 to 1.
float words(vec2 pixel) {
	float height = min(resolution.x, resolution.y) / 16.0; // of a line
	vec2 p = (pixel - 0.5 * resolution) / height;
	float fromTop = 0.5 * float(lineCount(hint)) - p.y;
	int row = int(floor(fromTop));
	// Two letters fill the width of a line's height.
	float column = 2.0 * p.x + 0.5 * float(lineLength(hint, row));
	// Not ink(): its fwidth would draw a line where the rows meet.
	return glyph(font, letter(hint, row, int(floor(column))),
			vec2(fract(column), 1.0 - fract(fromTop)), 1.0 / height);
}

void main() {
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / min(resolution.x, resolution.y);
	p += 0.03 * vec2(sin(0.5 * time), cos(0.37 * time)); // the flight sways
	float r = length(p), way = 0.3 / max(r, 0.01); // how far down the tunnel
	// The newest column of the history: its beat, and whether all is silent.
	vec4 newest = texelFetch(history, ivec2(int(mod(floor(time * 60.0), 512.0)), 0), 0);

	// Round the wall: 0 at the bottom, 1 at the top, the same on both sides.
	float turn = atan(p.x, -p.y) + TWIST * way * sin(0.23 * time);
	float up = abs(mod(turn + 3.1415927, 6.2831853) - 3.1415927) / 3.1415927;
	float place = mix(placeOf(50.0), placeOf(9000.0), up);
	float ago = (FAR - way) * SPEED, column = (time - ago) * 60.0 / 512.0;

	vec3 light = vec3(0.0);
	if (way < FAR && ago < time) {
		vec2 here = texture(history, vec2(fract(column), place)).rg;
		float before = texture(history, vec2(fract(column - 1.5 / 512.0), place)).r;
		// Loud is a ridge on the wall; its front edge catches the light.
		float edge = clamp(4.0 * (here.r - before), 0.0, 1.0);
		vec3 tint = mix(LOW_COLOR, HIGH_COLOR, smoothstep(0.1, 0.8, up));
		light = tint * (0.03 + 2.8 * here.r * here.r) + mix(tint, vec3(1.0), 0.7) * edge * here.r;
		light += 0.25 * tint * here.g * here.g; // the ring of a drum
		light *= smoothstep(FAR, 0.6 * FAR, way) * 0.8 + 0.2;
	}
	// The light at the end.
	light += mix(HIGH_COLOR, vec3(1.0), 0.6) * (0.5 + 1.2 * newest.g) * exp(-pow(r * FAR / 0.3, 2.0) * (1.0 - 0.5 * newest.g));
	color = vec4(1.0 - exp(-1.6 * light), 1.0);
	// Nothing plays, or it is not allowed: say so, rather than show a picture
	// that does not move. A quiet room is louder than nothing.
	if (newest.b > 0.95) {
		color.rgb = mix(0.4 * color.rgb, vec3(1.0), words(gl_FragCoord.xy));
	}
}
