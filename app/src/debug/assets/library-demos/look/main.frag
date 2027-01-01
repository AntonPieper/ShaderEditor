#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// Move the discs with one finger, throw them, and open two fingers: in each
// disc there are more. Once the start is out of sight, a dot at the edge
// shows where it is.
#include <look/look.glsl>
uniform vec2 resolution;
uniform float time;

// How much of a pixel lies inside a shape that is d away.
float fill(float d) {
	return clamp(0.5 - d * min(resolution.x, resolution.y), 0.0, 1.0);
}

void main(void) {
	float side = min(resolution.x, resolution.y);
	vec2 uv = gl_FragCoord.xy / resolution, size = resolution / side;
	vec2 q = (looked(uv) - 0.5) * size / 0.5;
	// How many pixels wide a cell is; one of the next is a fifth of it.
	float wide = 0.5 * side * lookedZoom(), hue = 0.0, inside = 1.0;
	vec3 color = vec3(0.08, 0.09, 0.12);
	for (int i = 0; i < 5; ++i) {
		vec2 cell = floor(q + 0.5);
		// In a disc only those that fit into it.
		if (i > 0 && length(cell) > 1.5) { inside = 0.0; }
		q -= cell;
		hue += 0.3 + 0.07 * cell.x + 0.11 * cell.y;
		vec3 ink = 0.58 + 0.38 * cos(6.2832 * (hue + vec3(0.0, 0.33, 0.67)));
		float disc = clamp(0.5 - (length(q) - 0.42) * wide, 0.0, 1.0);
		color = mix(color, ink, inside * disc * smoothstep(6.0, 24.0, wide));
		q *= 5.0;
		wide *= 0.2;
	}
	vec2 p = uv * size, home = shownAt(vec2(0.5)), edge = 0.05 / size;
	if (home != clamp(home, 0.0, 1.0)) {
		float far = length(p - clamp(home, edge, 1.0 - edge) * size);
		color = mix(color, vec3(0.08, 0.09, 0.12), fill(far - 0.03));
		color = mix(color, vec3(1.0), fill(far - 0.02));
	}
	// Until somebody does it: two fingers that open.
	if (lookedZoom() == 1.0 && looked(vec2(0.5)) == vec2(0.5)) {
		float beat = fract(0.5 * time), open = smoothstep(0.0, 0.7, beat), seen = 1.0 - smoothstep(0.75, 1.0, beat);
		vec2 way = vec2(0.8, 0.6), c = p - 0.5 * size;
		c = vec2(abs(dot(c, way)), dot(c, vec2(-way.y, way.x)));
		float far = length(c - vec2(0.07 + 0.2 * open, 0.0));
		color = mix(color, vec3(0.08, 0.09, 0.12), seen * fill(far - 0.055));
		color = mix(color, vec3(1.0), seen * fill(far - 0.042));
	}
	gl_FragColor = vec4(color, 1.0);
}
