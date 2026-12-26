#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// A glass of water: tilt the phone and the water stays level. The mark on the
// rim points north.
#include <sense/turn.glsl>
uniform vec2 resolution;
uniform float time;
uniform int screenTurn; // quarter turns of the screen, 0 to 3

// How much of a pixel lies inside a shape that is d away.
float fill(float d) {
	return clamp(0.5 - d * min(resolution.x, resolution.y), 0.0, 1.0);
}

void main(void) {
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / min(resolution.x, resolution.y);
	// The screen's axes, each in east, north and up: the last row is up on the
	// screen, the middle one north. Without sensors the glass stands upright.
	mat3 held = turnOf(attitude(), screenTurn);
	vec3 up = vec3(held[0].z, held[1].z, held[2].z), north = vec3(held[0].y, held[1].y, held[2].y);
	if (dot(up, up) < 0.5) { up = vec3(0.0, 1.0, 0.0); }
	float r = length(p), wave = 0.006 * sin(24.0 * dot(p, vec2(up.y, -up.x)) + 3.0 * time);
	vec3 color = mix(vec3(0.08, 0.09, 0.12), vec3(0.16, 0.18, 0.24), fill(r - 0.36));
	// Seen from above the glass is full of water to the eye.
	float deep = dot(p, up.xy) - 0.36 * max(up.z, 0.0) * up.z + wave;
	color = mix(color, mix(vec3(0.05, 0.3, 0.65), vec3(0.25, 0.7, 0.95), exp(12.0 * min(deep, 0.0))), fill(max(deep, r - 0.36)));
	color = mix(color, vec3(0.75, 0.8, 0.9), fill(abs(r - 0.37) - 0.01));
	if (length(north.xy) > 0.05) {
		color = mix(color, vec3(1.0, 0.35, 0.25), fill(length(p - 0.43 * normalize(north.xy)) - 0.028));
	}
	gl_FragColor = vec4(color, 1.0);
}
