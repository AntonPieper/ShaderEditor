#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The back camera as a pencil drawing. tone.frag takes the brightness,
// edges.frag finds the outlines, and this file draws both on paper: the
// darker it is, the more layers of strokes. The strokes belong to the
// paper, so they stay where they are while the picture moves under them.
// Change the spacing of the strokes first.
#pragma se target fps=30
#pragma se input "tone.frag" filter=linear
uniform sampler2D tone;
#pragma se input "edges.frag" filter=linear
uniform sampler2D edges;
// The grain of the paper, which the pencil only touches on top.
#pragma se input "../textures/noise.png" wrap=repeat filter=linear
uniform sampler2D paper;

#include "../lib/noise.glsl"

uniform vec2 resolution; // size of the screen in pixels

const float SPACING = 0.0125; // between two strokes, of the screen's short side
const vec3 PAPER = vec3(0.95, 0.925, 0.87);
const vec3 PENCIL = vec3(0.17, 0.17, 0.20);

// Strokes in one direction: how much pencil lies at p, 0..1. A stroke is
// about 18 spacings long, and as wide and dark as `press` says.
float strokes(vec2 p, float angle, float press) {
	if (press <= 0.0) {
		return 0.0; // too light for this layer
	}
	vec2 q = mat2(cos(angle), sin(angle), -sin(angle), cos(angle)) * p / SPACING;
	q.y += 0.3 * sin(0.21 * q.x + 0.5 * sin(0.17 * q.y)); // no hand draws a straight line
	float line = floor(q.y);
	float along = q.x / 18.0 + hash21(vec2(line, angle));
	float ends = 0.5 - abs(fract(along) - 0.5);
	float own = hash21(vec2(line, floor(along)));
	float off = abs(fract(q.y) - 0.5 - 0.25 * (own - 0.5));
	float wide = 0.12 + 0.26 * press;
	return (1.0 - smoothstep(wide - 0.12, wide + 0.12, off)) * smoothstep(0.0, 0.08, ends) *
		smoothstep(0.0, 0.25, press) * (0.65 + 0.35 * own);
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / unit;
	// The outline trembles a little, as a hand does.
	vec2 shake = 0.004 * (vec2(valueNoise(22.0 * p), valueNoise(22.0 * p + 50.0)) - 0.5);
	vec2 uv = gl_FragCoord.xy / resolution;
	float dark = 1.0 - texture2D(tone, uv).r;
	float edge = texture2D(edges, uv + shake * unit / resolution).r;

	// The drawing ends before the paper does, with a ragged edge.
	vec2 rim = 0.5 * resolution / unit - abs(p);
	float inside = smoothstep(0.03, 0.12, min(rim.x, rim.y) + 0.05 * valueNoise(9.0 * p));
	dark *= inside;

	// Four layers, each from a darker tone on and across the others.
	float pencil = 0.55 * strokes(p, 0.75, (dark - 0.18) / 0.5);
	pencil += 0.55 * strokes(p, 0.45, (dark - 0.42) / 0.4);
	pencil += 0.6 * strokes(p + 3.0, 2.2, (dark - 0.6) / 0.3);
	pencil += 0.6 * strokes(p + 7.0, 1.4, (dark - 0.76) / 0.2);
	pencil = max(pencil, 1.1 * edge * inside);

	// The paper's grain: light pencil leaves its hollows white.
	float grain = texture2D(paper, 1.6 * p).r;
	pencil *= 0.55 + 0.9 * grain;
	vec3 sheet = PAPER * (0.975 + 0.05 * grain) * (1.0 - 0.10 * dot(p, p));
	vec3 color = mix(sheet, PENCIL, 0.9 * (1.0 - exp(-1.5 * pencil)));
	gl_FragColor = vec4(color, 1.0);
}
