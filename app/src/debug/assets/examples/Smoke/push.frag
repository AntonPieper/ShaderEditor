#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// How fast the air moves after this step, before pressure had its say:
// it carries its own speed along, warm smoke rises, and a finger drags
// the air with it. An eighth of the screen is fine enough for air.
#pragma se target scale=0.125 fps=60
#pragma se input "flow.frag" frame=previous filter=linear
uniform sampler2D flow;
#pragma se input "smoke.frag" frame=previous filter=linear
uniform sampler2D smoke;
#pragma se input "finger.frag" frame=previous
uniform sampler2D finger;
#pragma se input "finger.frag"
uniform sampler2D fingerNow;

#include "fluid.glsl"
#include "../lib/noise.glsl"

uniform float time; // seconds since load

const float LIFT = 0.07; // how strongly smoke rises, on a screen 135 of these pixels wide
const float CALM = 0.997; // the share of its speed the air keeps each step

void main(void) {
	vec2 at = gl_FragCoord.xy;
	float unit = min(resolution.x, resolution.y);

	// What is here now was upstream a step ago, with the speed it had.
	vec2 v = unpackSigned(texture2D(flow, at / resolution)) * FASTEST;
	v = unpackSigned(texture2D(flow, (at - v) / resolution)) * FASTEST;
	v *= CALM;

	// Smoke rises, and a faint draught pushes it left and right.
	vec2 s = unpackTwo(texture2D(smoke, at / resolution));
	float warm = (s.x + 0.4 * s.y) * unit / 135.0;
	v.y += LIFT * warm;
	v.x += 0.05 * warm * (valueNoise(vec2(0.35 * mod(time, 9000.0), 5.0 * at.y / unit)) - 0.5);

	// The finger gives the air near it its own speed.
	vec4 a = texture2D(finger, vec2(0.5));
	vec4 b = texture2D(fingerNow, vec2(0.5));
	if (dot(a, a) > 0.0 && dot(b, b) > 0.0) {
		vec2 from = unpackTwo(a) * resolution;
		vec2 to = unpackTwo(b) * resolution;
		vec2 way = to - from;
		// Near the line it drew in this step, not only near its end.
		float along = clamp(dot(at - from, way) / max(dot(way, way), 1e-4), 0.0, 1.0);
		float d = distance(at, from + along * way) / (0.07 * unit);
		v = mix(v, way, 0.6 * exp(-d * d) * min(length(way), 1.0));
	}

	// Air leaves the screen only at the top.
	v *= step(1.0, at.x) * step(1.0, at.y) * step(at.x, resolution.x - 1.0);
	gl_FragColor = packSigned(v / FASTEST);
}
