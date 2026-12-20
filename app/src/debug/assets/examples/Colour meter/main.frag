#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Point the cross at something and read its colour. Hold a finger down
// to keep the picture and the colour. Three passes: view.frag is the
// camera's picture, meter.frag measures it, this file shows both.
#pragma se input "view.frag" filter=linear
uniform sampler2D view;
#pragma se input "meter.frag"
uniform sampler2D meter;

#include "../lib/digits.glsl"
#include "../lib/pack.glsl"

const float SWATCH = 0.3; // the swatch's share of the long side

uniform vec2 resolution; // size of the surface in pixels
uniform int pointerCount; // fingers on the screen now, 0..10

float channel(float i) {
	return unpack(texture2D(meter, vec2((i + 0.5) / 3.0, 0.5)).rg);
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 center = 0.5 * resolution / unit;
	vec2 p = gl_FragCoord.xy / unit - center;
	float px = 1.0 / unit;
	vec3 measured = vec3(channel(0.0), channel(1.0), channel(2.0));
	float held = pointerCount > 0 ? 1.0 : 0.0;

	// The view, darker towards its edge, so the eye goes to the cross.
	vec3 color = texture2D(view, gl_FragCoord.xy / resolution).rgb;
	float r = length(p);
	color *= 1.0 - 0.55 * smoothstep(0.1, 0.9, r);

	// The cross leaves the middle free. A ring of the measured colour
	// around it lets one compare it with what it was taken from.
	float ring = abs(r - 0.13);
	color *= 1.0 - 0.4 * smoothstep(0.05, 0.0, ring - 0.018);
	color = mix(color, vec3(1.0), smoothstep(px, -px, ring - 0.018 - 0.004));
	color = mix(color, measured, smoothstep(px, -px, ring - 0.018));
	vec2 c = abs(p);
	float lines = max(min(c.x, c.y) - 0.0025, abs(max(c.x, c.y) - 0.05) - 0.02);
	color = mix(color, vec3(0.0), 0.5 * smoothstep(3.0 * px, 0.0, lines));
	color = mix(color, vec3(1.0), smoothstep(px, -px, lines));

	// The swatch: at the bottom, or to the right in landscape.
	bool wide = resolution.x > resolution.y;
	float depth = 2.0 * SWATCH * (wide ? center.x : center.y);
	float into = wide ? p.x - center.x + depth : depth - center.y - p.y;
	color *= 1.0 - 0.5 * exp(min(into, 0.0) / 0.03);
	color = mix(color, measured, smoothstep(-px, px, into));
	if (into < 0.0) { // the rest is written on the swatch
		gl_FragColor = vec4(color, 1.0);
		return;
	}

	// #RRGGBB in black or white, whichever is easier to read on it: the
	// eye takes most of its lightness from green, little from blue.
	float size = 0.125;
	vec2 middle = wide ? vec2(center.x - 0.5 * depth, 0.0) : vec2(0.0, 0.5 * depth - center.y);
	if (wide) size = min(size, depth / 7.2);
	vec2 q = (p - middle) / size;
	float i = clamp(floor(q.x / 0.85 + 3.5), 0.0, 6.0); // which character
	float glyph = 16.0;
	if (i > 0.5) {
		float value = floor(channel(floor((i - 0.5) / 2.0)) * 255.0 + 0.5);
		float high = floor((value + 0.5) / 16.0);
		glyph = mod(i, 2.0) > 0.5 ? high : value - 16.0 * high;
	}
	float ink = size * sdGlyph(vec2(q.x - (i - 3.0) * 0.85, q.y), glyph);
	float light = dot(measured, vec3(0.3, 0.59, 0.11));
	vec3 text = light > 0.55 ? vec3(0.0) : vec3(1.0);
	color = mix(color, text, (i < 0.5 ? 0.5 : 0.95) * smoothstep(px, -px, ink - 0.0075));

	// A bar under it while the colour is held.
	vec2 bar = abs(q + vec2(0.0, 0.95)) - vec2(2.9, 0.03);
	color = mix(color, text, held * smoothstep(px, -px, size * max(bar.x, bar.y)));
	gl_FragColor = vec4(color, 1.0);
}
