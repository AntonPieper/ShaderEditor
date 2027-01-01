#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// Paint with your fingers. On the left is the next ink, in the middle the
// width of the brush, on the right a button that wipes it all away. The finger
// on a button never paints.
#pragma se input "paper.frag"
uniform sampler2D paper;
#pragma se input "hand.frag"
uniform sampler2D hand;
#include "layout.glsl"

// How much of a pixel lies inside a shape that is d away.
float fill(float d) {
	return clamp(0.5 - d * min(resolution.x, resolution.y), 0.0, 1.0);
}

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution, p = gl_FragCoord.xy / min(resolution.x, resolution.y);
	vec3 color = texture2D(paper, uv).rgb;
	vec4 now = texture2D(hand, vec2(0.25, 0.5)), held = texture2D(hand, vec2(0.75, 0.5));
	vec3 ink = inkOf(floor(now.r * 255.0 + 0.5)), dark = vec3(0.17, 0.19, 0.25), lit = vec3(0.3, 0.34, 0.44);

	// The ink: a drop of it, larger while held.
	Button b = inkButton();
	color = mix(color, mix(dark, lit, held.r), fill(buttonAway(b, p)));
	color = mix(color, ink, fill(length(p - b.at) - 0.05 - 0.015 * held.r));

	// The brush: a wedge, and a knob as wide as it paints.
	b = widthSlider();
	color = mix(color, mix(dark, lit, held.g), fill(buttonAway(b, p)));
	vec2 q = p - b.at;
	float along = clamp(q.x / 0.14 * 0.5 + 0.5, 0.0, 1.0);
	color = mix(color, vec3(0.5, 0.54, 0.64), fill(max(abs(q.y) - 0.5 * brushOf(along), abs(q.x) - 0.14)));
	color = mix(color, vec3(1.0), fill(length(q - vec2(0.28 * (now.g - 0.5), 0.0)) - 0.008 - brushOf(now.g)));

	// Wipe: a cross.
	b = wipeButton();
	color = mix(color, mix(dark, lit, held.b), fill(buttonAway(b, p)));
	q = abs(p - b.at);
	color = mix(color, vec3(0.9), fill(max(abs(q.x - q.y) * 0.7071 - 0.008, max(q.x, q.y) - 0.035)));
	gl_FragColor = vec4(color, 1.0);
}
