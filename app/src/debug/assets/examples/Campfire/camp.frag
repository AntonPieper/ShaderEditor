#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The place around the fire. Its colour is the one it has by the light
// of the stars; alpha says how much of the fire's light it takes.
#pragma se target scale=0.1 fps=1

#include "../lib/noise.glsl"

uniform vec2 resolution; // size of this picture in its large pixels

// A fir: 1 in tiers of branches that widen downwards.
float fir(vec2 p, float x, float foot, float height) {
	float t = (p.y - foot) / height;
	if (t < 0.0 || t > 1.0) {
		return 0.0;
	}
	float tiers = floor(height * 13.0) + 2.0;
	float tier = 1.0 - fract(t * tiers);
	float wide = height * 0.22 * (1.0 - t) * (0.45 + 0.55 * tier) + 0.004;
	return step(abs(p.x - x), wide);
}

// 1 in a log from a to b, r thick.
float timber(vec2 p, vec2 a, vec2 b, float r) {
	vec2 d = b - a;
	float h = clamp(dot(p - a, d) / dot(d, d), 0.0, 1.0);
	return step(distance(p, a + h * d), r);
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 cell = floor(gl_FragCoord.xy);
	vec2 p = (cell - resolution * vec2(0.5, 0.27)) / unit;
	float side = 0.5 * resolution.x / unit;
	float top = 0.73 * resolution.y / unit;

	// The sky in five flat steps, and a few stars, most of them faint.
	float up = clamp(p.y / top, 0.0, 1.0);
	float band = floor((1.0 - up) * 5.0 + 0.4 * hash21(cell)) / 5.0;
	vec4 color = vec4(mix(vec3(0.014, 0.019, 0.046), vec3(0.052, 0.086, 0.130), band), 0.0);
	float star = hash21(cell + 17.0);
	color.rgb += step(0.994, star) * step(0.25, up) * mix(0.12, 0.75, hash21(cell + 5.0) * hash21(cell + 9.0)) * vec3(0.85, 0.92, 1.0);

	// The far wood, then the firs around the clearing, darker as they
	// come nearer but with more of the fire on them.
	float ridge = 0.17 + 0.05 * sin(5.0 * p.x + 1.0) + 0.05 * hash21(vec2(floor(p.x * 34.0), 2.0));
	color = p.y < ridge ? vec4(0.032, 0.056, 0.080, 0.06) : color;
	float wood = 0.0;
	for (int i = 0; i < 12; ++i) {
		float k = float(i);
		float x = (k + 0.5) / 12.0 * 2.0 - 1.0;
		float h = (0.30 + 0.5 * abs(x) + 0.18 * hash21(vec2(k, 4.0))) * min(1.0, top / 1.2);
		wood = max(wood, fir(p, x * side + 0.05 * (hash21(vec2(k, 7.0)) - 0.5), 0.03, h));
	}
	color = mix(color, vec4(0.014, 0.028, 0.040, 0.16), wood);
	float front = max(fir(p, -side - 0.02, -0.06, min(1.25, 0.95 * top)), fir(p, side + 0.05, -0.08, min(1.0, 0.8 * top)));
	color = mix(color, vec4(0.005, 0.010, 0.016, 0.16), front);

	// The clearing: grass that takes the light in tufts.
	float ground = 0.035 + 0.008 * sin(9.0 * p.x);
	if (p.y < ground) {
		float tuft = hash21(floor(cell * vec2(0.5, 1.0)));
		color = vec4(0.012, 0.020, 0.022, 0.20 + 0.14 * step(0.75, tuft));
	}

	// A tent on the right, its open side to the fire.
	vec2 q = p - vec2(min(0.33, side - 0.16), 0.0);
	float roof = 0.24 - abs(q.x) * 1.35;
	if (q.y > -0.01 && q.y < roof) {
		color = vec4(0.030, 0.034, 0.045, q.x < 0.0 ? 1.0 : 0.45);
		float door = 0.17 - abs(q.x + 0.02) * 2.6;
		color = q.y < door ? vec4(0.010, 0.010, 0.014, 0.25) : color;
	}

	// A log to sit on, and the wood and stones of the fire.
	float seat = timber(p, vec2(-0.40, -0.05), vec2(-0.21, -0.06), 0.022);
	color = mix(color, vec4(0.025, 0.018, 0.016, p.y > -0.048 ? 0.9 : 0.12), seat);
	float logs = max(timber(p, vec2(-0.12, -0.035), vec2(0.09, 0.015), 0.014), timber(p, vec2(0.12, -0.035), vec2(-0.09, 0.015), 0.014));
	color = mix(color, vec4(0.030, 0.015, 0.010, 0.12), logs);
	for (int i = 0; i < 7; ++i) {
		float k = float(i) - 3.0;
		vec2 at = vec2(0.052 * k, -0.055 + 0.003 * k * k);
		color = distance(p * vec2(1.0, 1.2), at * vec2(1.0, 1.2)) < 0.021 ?
			vec4(0.045, 0.048, 0.058, p.y > at.y ? 0.62 : 0.10) : color;
	}
	gl_FragColor = color;
}
