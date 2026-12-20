#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Three mirrors and a handful of broken glass. Turn the tube with a
// finger; the pieces tumble. Change SIDE first.
#pragma se input "glass.frag" filter=linear
uniform sampler2D glass; // the pieces, see there for their colours

#include "../lib/noise.glsl"

const float SIDE = 0.62; // side of the triangle of mirrors; the screen's short side is 1
const float LOSS = 0.78; // what a mirror gives back of the light

uniform vec2 resolution; // size of the surface in pixels

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / unit;
	float far = length(p);

	// Fold. The mirrors stand on the sides of a triangle with one corner
	// in the middle of the screen. A point behind a mirror is seen where
	// its mirror image is, so flip it over, until it is in front of all.
	float height = 0.8660254 * SIDE;
	vec2 left = vec2(0.8660254, -0.5); // at a right angle to the left side
	vec2 right = vec2(0.8660254, 0.5); // and to the right one
	float light = 1.35; // so that the middle is bright after the fall-off below
	for (int i = 0; i < 8; ++i) {
		vec3 behind = vec3(-p.y, -dot(p, left), dot(p, right) - height);
		if (max(behind.x, max(behind.y, behind.z)) <= 0.0) break;
		if (behind.x > 0.0) { p.y = -p.y; light *= LOSS; }
		float d = min(dot(p, left), 0.0);
		p -= 2.0 * d * left;
		light *= d < 0.0 ? LOSS : 1.0;
		d = max(dot(p, right) - height, 0.0);
		p -= 2.0 * d * right;
		light *= d > 0.0 ? LOSS : 1.0;
	}
	float seam = min(p.y, min(dot(p, left), height - dot(p, right)));

	// What lies there, at the place in the triangle where p is now.
	vec3 color = texture2D(glass, p / vec2(SIDE, height)).rgb;

	// Less light from every mirror, a dark joint between them, and the
	// round end of the tube.
	color *= light * (0.45 + 0.55 * smoothstep(0.0, 0.012, seam));
	color *= (1.0 - smoothstep(0.15, 1.15, far));
	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0; // against banding
	gl_FragColor = vec4(color, 1.0);
}
