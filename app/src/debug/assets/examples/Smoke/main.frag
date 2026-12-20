#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Smoke one can stir: a real fluid in small pictures. In each frame
// push.frag moves the air, pressure1 to pressure4.frag and flow.frag make
// it flow around itself, smoke.frag carries the smoke along, and this
// file lights it. Change the two colours first.
#pragma se input "smoke.frag" filter=linear
uniform sampler2D smoke;

#include "../lib/pack.glsl"
#include "../lib/noise.glsl"
#include "stick.glsl"

uniform vec2 resolution; // size of the screen in pixels
uniform float time; // seconds since load

const vec3 SMOKE = vec3(0.72, 0.80, 0.90);
const vec3 THIN = vec3(0.30, 0.20, 0.55); // a finger's smoke where it is thin
const vec3 THICK = vec3(1.0, 0.50, 0.42); // and where it is thick

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 s = unpackTwo(texture2D(smoke, gl_FragCoord.xy / resolution));
	vec2 thick = 1.0 - exp(-vec2(2.2, 1.8) * s);

	// A dark room, a little lighter around the ember.
	vec2 p = (gl_FragCoord.xy - EMBER * resolution) / unit;
	float near = length(p);
	vec3 glow = vec3(1.0, 0.45, 0.15) * exp(-5.0 * near);
	vec3 color = vec3(0.015, 0.018, 0.03) + 0.06 * glow;

	// Smoke near the ember catches its light.
	color = mix(color, SMOKE * (0.75 + 0.25 * thick.x) + 0.9 * glow, 0.85 * thick.x);
	color = mix(color, mix(THIN, THICK, thick.y * thick.y) + 0.5 * glow, 0.85 * thick.y);

	// The stick, and the ember at its tip, which breathes.
	float stick = (1.0 - smoothstep(0.004, 0.0055, abs(p.x))) * step(p.y, 0.0);
	float breath = 0.85 + 0.15 * sin(1.3 * mod(time, 628.3185));
	color = mix(color, vec3(0.16, 0.09, 0.07) * (0.35 + 2.5 * exp(14.0 * p.y)), stick);
	color += breath * vec3(1.0, 0.42, 0.12) * (1.0 - smoothstep(0.004, 0.011, length(p * vec2(1.0, 0.6))));
	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0;
	gl_FragColor = vec4(color, 1.0);
}
