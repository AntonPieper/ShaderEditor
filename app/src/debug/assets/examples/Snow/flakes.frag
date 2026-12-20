#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The falling snow, white in red: layers from far to near, each larger,
// faster, fewer and further out of focus.
#pragma se target scale=0.5 fps=30

#include "../lib/noise.glsl"
#include "view.glsl"

uniform vec2 resolution; // size of this pass's picture in pixels
uniform float time; // seconds since load
uniform vec2 offset; // home screen page, x 0..1 from first to last
uniform vec3 gravity; // m/s^2 along the phone's axes; 0 without a sensor

#define LAYERS 5
const float SPEED = 1.0;
const float WIND = 0.22; // sideways for one down

void main(void) {
	vec2 p = gl_FragCoord.xy / min(resolution.x, resolution.y);
	float view = lean(resolution, offset, gravity);
	float hour = mod(time, 3600.0) / 3600.0;
	float light = 0.0;
	for (int i = 0; i < LAYERS; ++i) {
		float near = float(i) / float(LAYERS - 1); // 0 far .. 1 near
		float cell = mix(0.055, 0.34, near * near);
		// Whole cells an hour, after which the same flakes come again:
		// so nothing jumps when the hour wraps.
		float down = floor(3600.0 * SPEED * mix(0.045, 0.20, near) / cell);
		vec2 round_ = vec2(floor(down * WIND), down);
		vec2 q = vec2(p.x + 0.10 * view * near, p.y) / cell + round_ * hour;
		// Rows are set off against each other and sway on their own.
		float row = mod(floor(q.y), down);
		float h = hash21(vec2(row, 7.0 + near));
		q.x += 17.0 * h + 0.3 * sin(6.2831853 * (h + floor(400.0 + 300.0 * h) * hour));
		vec2 id = vec2(mod(floor(q.x), round_.x), row) + 0.25 * near;
		vec2 r = vec2(hash21(id + 0.3), hash21(id.yx + 0.6));
		float size = mix(0.0022, 0.017, near * near) * (0.6 + 0.7 * r.x) / cell;
		float d = distance(fract(q), 0.2 + 0.6 * r) / size;
		light += (1.0 - smoothstep(mix(0.5, 0.0, near), 1.0, d)) * mix(0.50, 0.26, near) * step(hash21(id + 0.9), 0.75);
	}
	gl_FragColor = vec4(light, 0.0, 0.0, 1.0);
}
