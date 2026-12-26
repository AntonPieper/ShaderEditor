#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// Put fingers on it: each gets a disc, and a tail as long as it is fast. A tap
// adds a dot below. Without a finger a ring shows where to touch.
#include <touch/touch.glsl>
uniform vec2 resolution;
uniform float time;

// How much of a pixel lies inside a shape that is d away.
float fill(float d) {
	return clamp(0.5 - d * min(resolution.x, resolution.y), 0.0, 1.0);
}

float line(vec2 p, vec2 a, vec2 b) {
	vec2 ab = b - a;
	return length(p - a - ab * clamp(dot(p - a, ab) / max(dot(ab, ab), 1.0e-6), 0.0, 1.0));
}

void main(void) {
	vec2 size = resolution / min(resolution.x, resolution.y), p = gl_FragCoord.xy / resolution * size;
	vec3 color = vec3(0.08, 0.09, 0.12);
	int taps = 0;
	bool any = false;
	for (int i = 0; i < 10; ++i) {
		Finger f = finger(i);
		taps += f.taps;
		if (f.down) {
			any = true;
			vec3 ink = 0.6 + 0.4 * cos(6.2832 * (0.31 * float(i) + vec3(0.55, 0.75, 0.0)));
			color = mix(color, 0.6 * ink, fill(line(p, f.at * size, (f.at - 0.15 * f.speed) * size) - 0.025));
			color = mix(color, ink, fill(length(p - f.at * size) - 0.09));
		}
	}
	if (!any) {
		float beat = fract(0.6 * time), d = length(p - 0.5 * size);
		color = mix(color, vec3(0.9), fill(d - 0.05));
		color = mix(color, vec3(0.9), (1.0 - beat) * fill(abs(d - 0.05 - 0.15 * beat) - 0.006));
	}
	// The taps, up to ten and then from the start.
	vec2 q = p - vec2(0.5 * size.x - 0.36, 0.08);
	float n = clamp(floor(q.x / 0.08 + 0.5), 0.0, 9.0), full = mod(float(taps), 10.0);
	full = taps > 0 && full == 0.0 ? 10.0 : full;
	color = mix(color, n < full ? vec3(1.0, 0.75, 0.3) : vec3(0.25), fill(length(q - vec2(0.08 * n, 0.0)) - 0.02));
	gl_FragColor = vec4(color, 1.0);
}
