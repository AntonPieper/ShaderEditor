#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The folds, with no colour yet: r light, g dye, b sheen, all 0..1.
#pragma se pass scale=0.125 fps=10

uniform vec2 resolution; // size of this pass's picture in pixels
// Seconds since load; Adjust can make them pass faster.
#pragma se control min=0.25 max=5.0
uniform float time;

const float PERIOD = 1800.0; // seconds until everything repeats
// How close the folds lie.
#pragma se control min=0.5 max=1.5
const float FOLDS = 1.0;

// An angle that turns `n` times, a whole number, in PERIOD. `time` grows for
// days, and sin() of a large number is coarse on a phone.
float turn(float n) {
	return 6.2831853 * n * fract(time / PERIOD);
}

// Where a point lies across the folds: whole numbers are the hems. Straight
// stripes, bent by two slower waves until they swell, narrow and lean.
float across(vec2 p) {
	p += 0.28 * sin(1.6 * p.yx + vec2(turn(9.0), 2.0 - turn(7.0)));
	p += 0.10 * sin(3.4 * p.yx + vec2(4.0 - turn(12.0), turn(15.0)));
	return FOLDS * (1.15 * p.x + 0.95 * p.y) + 3.0 * fract(time / PERIOD);
}

void main(void) {
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / min(resolution.x, resolution.y);
	float a = across(p);
	float fold = floor(a);
	float f = a - fold; // 0 at the hem of this fold, 1 under the next one

	// Light falls on the hem and dies away into the shadow of the next.
	float hem = smoothstep(0.0, 0.035, f);
	float r = hem * (0.18 + 0.82 * exp(-2.2 * f)) * (1.0 - 0.55 * smoothstep(0.55, 1.0, f));
	r = mix(0.10, r, hem);
	// The dye turns by a third from fold to fold: `a` starts again three
	// folds lower after PERIOD, and that must not show.
	float g = 0.5 + 0.5 * sin(1.3 * p.x - 1.7 * p.y + 2.0943951 * a + turn(5.0));
	float b = hem * exp(-14.0 * f) * (0.35 + 0.65 * g);
	gl_FragColor = vec4(r, g, b, 1.0);
}
