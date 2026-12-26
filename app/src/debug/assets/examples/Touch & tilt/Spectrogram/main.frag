#version 300 es
precision highp float;

/// Every tone of the last seconds, as a picture you can read.
///
/// Up is higher, right is now. Left stand the hertz, right the keys of a
/// piano with every C; the numbers below are seconds ago. A sung tone is a
/// ladder of lines, a clap a wall, a whistle one thin line.
/// It hears the microphone. "Listen to" in Adjust changes that to what the
/// phone plays, from any app.
/// Change first: RANGE in History.frag, SECONDS, LOW and HIGH in scale.glsl.
///
/// #microphone #visualizer #tool

#pragma se input "History.frag" filter=linear
uniform sampler2D history;
#pragma se input "lib/spectrum/notes.frag" filter=linear
uniform highp sampler2D notes;
#pragma se input "lib/spectrum/beat.frag"
uniform highp sampler2D beat;
#pragma se input "Scale.frag"
uniform sampler2D printed;
#pragma se input "hint.txt" as=text
uniform highp usampler2D hint;
#pragma se input "lib/text/font.png"
uniform sampler2D font;
#include <spectrum/spectrum.glsl>
#include <text/text.glsl>
#include "scale.glsl"

uniform vec2 resolution;
uniform float time;
out vec4 color;

// From silence to loud: brighter all the way, so it reads without colours too.
vec3 heat(float t) {
	vec3 c = mix(vec3(0.012, 0.012, 0.035), vec3(0.23, 0.07, 0.42), smoothstep(0.0, 0.3, t));
	c = mix(c, vec3(0.78, 0.20, 0.40), smoothstep(0.25, 0.55, t));
	c = mix(c, vec3(0.99, 0.58, 0.22), smoothstep(0.5, 0.78, t));
	return mix(c, vec3(1.0, 0.97, 0.80), smoothstep(0.75, 1.0, t));
}

/// The words of hint.txt in the middle, between numbers and keys, 0 to 1.
float words(vec2 pixel) {
	float height = min(keys, resolution.y) / 18.0; // of a line
	vec2 p = (pixel - 0.5 * vec2(keys, resolution.y)) / height;
	float fromTop = 0.5 * float(lineCount(hint)) - p.y;
	int row = int(floor(fromTop));
	// Two letters fill the width of a line's height.
	float column = 2.0 * p.x + 0.5 * float(lineLength(hint, row));
	// Not ink(): its fwidth would draw a line where the rows meet.
	return glyph(font, letter(hint, row, int(floor(column))),
			vec2(fract(column), 1.0 - fract(fromTop)), 1.0 / height);
}

void main() {
	measure(resolution);
	vec2 p = gl_FragCoord.xy;
	vec4 sheet = texelFetch(printed, ivec2(p), 0);
	float place = placeAt(p.y), ago = (1.0 - p.x / keys) * SECONDS;
	if (p.y > foot && p.x > keys) { // the key that sounds lights up
		float key = floor(place * OCTAVES * 12.0 + 0.5) / 12.0 / OCTAVES;
		float loud = shown(texture(notes, vec2(key, 0.5)).g, texelFetch(beat, ivec2(0), 0), 45.0);
		color = vec4(mix(sheet.rgb, vec3(1.0, 0.5, 0.15) * (0.3 + sheet.rgb), loud * loud), 1.0);
	} else {
		float loud = texture(history, vec2(fract((time - ago) * 60.0 / 512.0), place)).r;
		color = vec4(mix(heat(ago < time ? min(1.35 * loud, 1.0) : 0.0), sheet.rgb, sheet.a), 1.0);
	}
	// Nothing arrives, or it is not allowed: say so, rather than show an empty
	// scale. A quiet room is louder than nothing.
	float now = mod(floor(time * 60.0), 512.0);
	if (texelFetch(history, ivec2(int(now), 0), 0).b > 0.95) {
		color.rgb = mix(color.rgb, vec3(1.0), words(p));
	}
}
