#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The moon as it is tonight: its real phase from the date, and the seas and
// craters where they are (map.glsl). Change first: SIZE and TURN.
// It changes by half a degree an hour, so one picture a second is plenty,
// and the dear work on seas and craters costs next to nothing.
#pragma se target fps=1

#include "../lib/noise.glsl"
#include "map.glsl"

uniform vec2 resolution; // size of the surface in pixels
uniform vec4 date; // year, month 0..11, day 1..31, seconds since midnight

const float SIZE = 0.39; // radius, as a share of the shorter side
const float TURN = 0.0; // degrees; 180 is how the southern half sees it
const float EARTHSHINE = 0.13; // light of the earth on the dark part

// How far the moon has run from the sun, in radians: 0 new, pi/2 first
// quarter, pi full. The mean angle plus the five largest swings of the
// orbit (J. Meeus, Astronomical Algorithms, chapter 48): at most half a
// degree off from 2020 to 2060. `date` is local time and the formula wants
// UTC; a shader cannot know the difference, which adds up to 7 degrees.
float elongation(void) {
	// Days since 2000-01-01 12:00. January and February count as months
	// 13 and 14 of the year before, so that the leap day comes last.
	float y = date.x - (date.y < 2.0 ? 1.0 : 0.0);
	float m = date.y + (date.y < 2.0 ? 13.0 : 1.0);
	float days = floor(365.25 * (y - 2000.0)) + floor(30.6001 * (m + 1.0))
		- floor(y / 100.0) + floor(y / 400.0) + date.z - 48.5 + date.w / 86400.0;
	float mean = radians(mod(297.85 + 12.190749 * days, 360.0));
	float moon = radians(mod(134.963 + 13.064993 * days, 360.0));
	float sun = radians(mod(357.529 + 0.985600 * days, 360.0));
	return mean + radians(6.289 * sin(moon) - 2.1 * sin(sun)
		+ 1.274 * sin(2.0 * mean - moon) + 0.658 * sin(2.0 * mean)
		+ 0.214 * sin(2.0 * moon));
}

// One cell in twenty holds a star; most are faint, a few bright.
vec3 stars(vec2 p) {
	vec2 cell = floor(p);
	vec2 at = 0.15 + 0.7 * vec2(hash21(cell + 31.7), hash21(cell + 57.3));
	float rank = hash21(cell) / 0.05;
	float light = rank < 1.0 ? 0.12 + 0.7 * rank * rank * rank * rank : 0.0;
	return light * (1.0 - smoothstep(0.0, 0.075, distance(fract(p), at))) * vec3(0.85, 0.92, 1.0);
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = gl_FragCoord.xy - resolution * vec2(0.5, 0.56);
	p /= SIZE * unit;
	float r = length(p);
	float px = 1.0 / (SIZE * unit);
	float phase = elongation();
	float full = 0.5 - 0.5 * cos(phase); // lit share of the disc

	// A breath of light around it, as through thin air.
	vec3 halo = vec3(0.5, 0.6, 0.8) * 0.05 * full * exp(-3.5 * max(r - 1.0, 0.0));
	halo += (hash21(gl_FragCoord.xy) - 0.5) / 255.0;
	if (r > 1.0 + px) {
		gl_FragColor = vec4(halo + stars(gl_FragCoord.xy / unit * 22.0), 1.0);
		return;
	}

	// The point of the ball under this pixel: x right, y north, z to us.
	float a = radians(TURN);
	p = mat2(cos(a), sin(a), -sin(a), cos(a)) * p;
	vec3 n = vec3(p, sqrt(max(1.0 - r * r, 0.0)));
	float dark = seas(n);
	float tone = brightness(n, dark);
	vec3 bumpy = normalize(n + relief(n, dark));

	// Moon dust throws light back where it came from, so the full moon is
	// as bright at its rim as in the middle (the law of Lommel-Seeliger).
	vec3 toSun = vec3(sin(phase), 0.0, -cos(phase));
	float lit = max(dot(bumpy, toSun), 0.0);
	float sunlight = lit / (lit + max(n.z, 0.05)) * smoothstep(-0.02, 0.08, dot(n, toSun));
	vec3 color = tone * vec3(1.0, 0.97, 0.91) * 1.6 * sunlight;
	// Seen from the moon, the earth is full when the moon is new.
	color += tone * vec3(0.55, 0.75, 1.0) * EARTHSHINE * (1.0 - full) * (0.5 + 0.5 * n.z);

	float disc = 1.0 - smoothstep(1.0 - px, 1.0 + px, r);
	gl_FragColor = vec4(mix(halo, color, disc), 1.0);
}
