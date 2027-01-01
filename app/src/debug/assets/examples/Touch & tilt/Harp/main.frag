#version 300 es
precision highp float;

/// A harp whose strings sound and swing.
///
/// Draw a finger across the strings; several fingers play chords.
/// strings.frag makes the sound. The picture knows nothing of your fingers:
/// it hears which notes are in the sound (heard.frag) and lets those strings
/// swing. Change first: the tuning in harp.glsl.
///
/// #music #sound #game

#pragma se sound "strings.frag"
#pragma se input "heard.frag"
uniform sampler2D heard; // how loud each string's note is, the square root

#include <noise/noise.glsl>
#include "harp.glsl"

const float SWING = 0.027; // how far a string swings to each side

uniform vec2 resolution; // size of the picture in pixels
out vec4 color;

void main() {
	vec2 uv = gl_FragCoord.xy / resolution;
	float px = 1.0 / resolution.x;

	// The nearest string, and how far up on it one is: 0..1.
	float spot = (uv.x - place(0)) / 0.07; // in strings, from the first
	float at = clamp(spot, 0.0, float(STRINGS - 1));
	int i = int(at + 0.5);
	float low = 0.13 + 0.16 * uv.x;
	float high = 0.93 - 0.30 * uv.x + 0.05 * sin(7.0 * uv.x + 0.6);
	float up = (uv.y - low) / (high - low);

	// The room, lit by the strings that sound: by both one stands between.
	vec4 left = texelFetch(heard, ivec2(int(at), 0), 0);
	vec4 right = texelFetch(heard, ivec2(min(int(at) + 1, STRINGS - 1), 0), 0);
	float glow = mix(left.r, right.r, smoothstep(0.0, 1.0, fract(at)));
	glow *= 1.0 - smoothstep(0.0, 1.0, abs(spot - at)); // gone a string past the ends
	vec3 tint = 0.55 + 0.45 * cos(6.2831853 * (at / 14.0 + vec3(0.02, 0.22, 0.42)));
	color = vec4(mix(vec3(0.045, 0.03, 0.06), vec3(0.10, 0.055, 0.075), uv.y), 1.0);
	color.rgb += 0.5 * tint * glow * glow * (1.0 - smoothstep(0.2, 1.25, abs(2.0 * up - 1.0)));

	// The string. The eye is too slow for its swing and sees where it is
	// most of the time: at both ends of it, where it turns round.
	float loud = texelFetch(heard, ivec2(i, 0), 0).r;
	float reach = SWING * loud * sin(3.1415927 * clamp(up, 0.0, 1.0));
	float away = abs(uv.x - place(i));
	float thick = 0.0030 - 0.00012 * float(i);
	float line = smoothstep(thick + px, thick, away - reach) * smoothstep(-thick - px, -thick, away - reach);
	float veil = smoothstep(px, -px, away - reach) * thick / sqrt(max(reach * reach - away * away, thick * thick));
	vec3 gut = mix(vec3(0.80, 0.70, 0.55), 0.4 + tint, loud);
	if (up > 0.0 && up < 1.0) {
		color.rgb += gut * (line * mix(0.75, 0.6, loud) + 0.8 * veil);
	}

	// The wood: the neck above, the body below, and pegs in the neck.
	float body = min(uv.y - high, 0.055 - 0.02 * uv.x - (uv.y - high));
	float foot = min(low - uv.y, uv.y - low + 0.075);
	float wood = max(body, foot);
	float grain = fbm(vec2(3.0, 90.0) * vec2(uv.x, 1.0 + uv.y - (body > foot ? high : low)));
	vec3 oak = mix(vec3(0.30, 0.13, 0.05), vec3(0.62, 0.33, 0.14), grain);
	oak *= 0.55 + 0.6 * smoothstep(0.0, 0.03, wood) + 0.5 * glow * tint;
	color.rgb = mix(color.rgb, oak, smoothstep(0.0, 0.002, wood));
	// Each just past an end of its string, in the picture's widths.
	vec2 peg = vec2(uv.x - place(i), (uv.y - (body > foot ? high : low)) * resolution.y / resolution.x
			- (body > foot ? 0.009 : -0.009));
	color.rgb = mix(color.rgb, vec3(0.95, 0.80, 0.50), 1.0 - smoothstep(0.008, 0.010, length(peg)));
	color.rgb += (hash21(gl_FragCoord.xy) - 0.5) / 255.0; // against banding
}
