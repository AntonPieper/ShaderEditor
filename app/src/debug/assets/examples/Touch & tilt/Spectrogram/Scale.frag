#version 300 es
precision highp float;

/// What is printed over the picture: hertz, seconds and the piano. It reads
/// no time, so it is drawn once and then costs nothing. a: how much it covers.

#include <spectrum/tones.glsl>
#include <digits/digits.glsl>
#include "scale.glsl"

uniform vec2 resolution;
out vec4 color;

void main() {
	measure(resolution);
	vec2 p = gl_FragCoord.xy;
	color = vec4(0.0);
	float ink = 1e3; // the distance to the nearest writing, in pixels

	if (p.y < foot) { // seconds ago
		float second = keys / SECONDS, ago = floor((keys - p.x) / second + 0.5);
		color = vec4(0.012, 0.012, 0.035, 1.0);
		if (ago > 0.0 && ago < SECONDS) ink = unit * sdNumber((p - vec2(keys - ago * second, 0.5 * foot)) / unit, ago, 0);
	} else if (p.x < keys) { // 100, 200, 500, 1000 and so on: a line, its number on it
		float hertz = hertzAt(placeAt(p.y + 1.0));
		float ten = pow(10.0, floor(log(hertz) / log(10.0)));
		hertz = ten * (hertz < 2.0 * ten ? 1.0 : hertz < 5.0 * ten ? 2.0 : 5.0);
		vec2 q = p - vec2(0.6 * unit, heightOf(hertz));
		color = vec4(vec3(1.0), 0.16 * (1.0 - smoothstep(0.0, 1.0, abs(q.y))));
		q -= vec2(0.425 * wholeDigits(hertz), 0.9) * unit;
		if (hertz >= LOW) ink = unit * sdNumber(q / unit, hertz, 0);
	} else { // 12 keys an octave
		float keyed = placeAt(p.y) * OCTAVES * 12.0 + 0.5, key = floor(keyed), size = tall / OCTAVES / 12.0;
		int name = int(mod(key + 9.0, 12.0)); // 0 is C, 1 its sharp
		bool black = name == 1 || name == 3 || name == 6 || name == 8 || name == 10;
		float gap = (0.5 - abs(fract(keyed) - 0.5)) * size;
		color = vec4((black && p.x < keys + 2.2 * unit ? vec3(0.05) : vec3(0.55)) * smoothstep(0.3, 1.3, gap), 1.0);
		// Every C has its name and the number of its octave, beside the black keys.
		float c = floor(placeAt(p.y) * OCTAVES - 0.25 + 0.5); // octaves above the lowest C
		vec2 q = (p - vec2(keys + 2.88 * unit, heightOf(hertzAt((c + 0.25) / OCTAVES)))) / (0.85 * unit);
		float d = min(sdGlyph(q + vec2(0.4, 0.0), 12.0), sdGlyph(q - vec2(0.4, 0.0), c + 1.0));
		color.rgb *= smoothstep(-0.5, 0.5, (d - 0.09) * 0.85 * unit);
	}
	// Light writing with a dark rim, to be read on any picture.
	float white = smoothstep(0.07 * unit + 0.6, 0.07 * unit - 0.6, ink);
	float rim = 0.75 * smoothstep(0.45 * unit, 0.15 * unit, ink);
	color = mix(color, vec4(vec3(white), 1.0), max(rim, white));
}
