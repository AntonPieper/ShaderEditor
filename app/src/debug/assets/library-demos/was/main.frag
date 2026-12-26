#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// The old names: a line from where the last touch began to where it is, warm
// while a finger is down, and a ring for each finger.
#include <was/touch.glsl>
uniform vec2 resolution;

// How much of a pixel lies inside a shape that is d away.
float fill(float d) {
	return clamp(0.5 - d * min(resolution.x, resolution.y), 0.0, 1.0);
}

float line(vec2 p, vec2 a, vec2 b) {
	vec2 ab = b - a;
	return length(p - a - ab * clamp(dot(p - a, ab) / max(dot(ab, ab), 1.0e-6), 0.0, 1.0));
}

void main(void) {
	float side = min(resolution.x, resolution.y);
	vec2 p = gl_FragCoord.xy / side, touch = wasTouch(resolution) / side, start = wasStart(resolution) / side;
	int count = wasCounted();
	if (touch == vec2(0.0)) { // nobody has touched it yet
		start = resolution / side * vec2(0.3, 0.35);
		touch = resolution / side * vec2(0.7, 0.65);
	}
	vec3 ink = wasMouse(resolution).z > 0.0 ? vec3(1.0, 0.6, 0.25) : vec3(0.35, 0.6, 0.85);
	vec3 color = mix(vec3(0.08, 0.09, 0.12), 0.7 * ink, fill(line(p, start, touch) - 0.008));
	color = mix(color, ink, fill(abs(length(p - start) - 0.035) - 0.007));
	color = mix(color, ink, fill(length(p - touch) - 0.045));
	for (int i = 0; i < 10; ++i) {
		if (i < count) {
			color = mix(color, vec3(0.95), fill(abs(length(p - wasPointer(i, resolution).xy / side) - 0.1) - 0.006));
		}
	}
	gl_FragColor = vec4(color, 1.0);
}
