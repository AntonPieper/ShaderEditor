#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The drawing: every finger paints, but one that came down on a button.
#pragma se input self frame=previous
uniform sampler2D before;
#pragma se input "hand.frag"
uniform sampler2D hand;
#include "layout.glsl"
uniform highp int frame;

void main(void) {
	float side = min(resolution.x, resolution.y);
	vec2 uv = gl_FragCoord.xy / resolution, size = resolution / side, p = uv * size;
	vec4 now = texture2D(hand, vec2(0.25, 0.5));
	vec3 color = texture2D(before, uv).rgb;
	if (frame == 0 || now.b > 0.5) { color = vec3(0.08, 0.09, 0.12); }
	if (frame == 0) {
		// Something is drawn already: three waves.
		for (int i = 0; i < 3; ++i) {
			float k = float(i), x = clamp(p.x, 0.1 * size.x, 0.9 * size.x), a = 7.0 * x / size.x + 0.9 * k;
			float up = p.y - 0.6 * size.y - 0.13 * (k - 1.0) - 0.08 * sin(a), steep = 0.56 / size.x * cos(a);
			float away = length(vec2(p.x - x, up / sqrt(1.0 + steep * steep)));
			color = mix(color, inkOf(k), clamp(0.5 + (0.022 - away) * side, 0.0, 1.0));
		}
	}
	float wide = brushOf(now.g);
	vec3 ink = inkOf(floor(now.r * 255.0 + 0.5));
	for (int i = 0; i < 10; ++i) {
		Finger f = finger(i);
		if ((f.down || f.goes) && !buttonBegan(inkButton(), f) && !buttonBegan(widthSlider(), f)
				&& !buttonBegan(wipeButton(), f)) {
			vec2 a = f.before * size, way = f.at * size - a;
			float along = clamp(dot(p - a, way) / max(dot(way, way), 1.0e-6), 0.0, 1.0);
			color = mix(color, ink, clamp(0.5 + (wide - length(p - a - along * way)) * side, 0.0, 1.0));
		}
	}
	gl_FragColor = vec4(color, 1.0);
}
