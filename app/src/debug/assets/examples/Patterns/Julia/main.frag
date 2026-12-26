#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// #fractal #math

// A Julia set: take a point, square it and add a constant, again and
// again. Some points fly away, some never do; the picture is the border
// between them. Move a finger: it is the constant.

#pragma se input "constant.frag"
uniform sampler2D constant;

#include <noise/noise.glsl>
#include <pack/pack.glsl>
#include "path.glsl"

const float ZOOM = 1.02; // half the short side, in units of the plane
const vec3 DEEP = vec3(0.012, 0.02, 0.05); // far away
const vec3 COOL = vec3(0.07, 0.25, 0.42); // closer
const vec3 WARM = vec3(1.0, 0.62, 0.25); // at the border
const float FAR = 1e4; // |z|^2 from where a point never comes back

uniform vec2 resolution; // size of the surface in pixels
uniform float time; // seconds since load

// The one rule: square z and add c.
vec2 next(vec2 z, vec2 c, inout float spread) {
	spread *= 2.0 * length(z);
	return vec2(z.x * z.x - z.y * z.y, 2.0 * z.x * z.y) + c;
}

void main(void) {
	float px = 2.0 * ZOOM / min(resolution.x, resolution.y); // a pixel on the plane
	vec2 z = (gl_FragCoord.xy - 0.5 * resolution) * px;
	if (resolution.y > resolution.x) z = vec2(z.y, -z.x); // the set is wide
	vec4 pull = texture2D(constant, vec2(0.5));
	vec2 c = path(time) + 4.0 * vec2(unpack(pull.rg), unpack(pull.ba)) - 2.0;

	// Follow the point, and how far two neighbours drift apart, `spread`:
	// each squaring takes them 2 |z| times as far. Two steps a round.
	// Most points are gone after a few, and stop costing anything.
	float spread = 1.0, steps = 0.0, trap = 1e3;
	float r = dot(z, z);
	for (int i = 0; i < 32; ++i) {
		z = next(z, c, spread); r = dot(z, z); steps += 1.0;
		if (r > FAR) break;
		trap = min(trap, r);
		z = next(z, c, spread); r = dot(z, z); steps += 1.0;
		if (r > FAR) break;
		trap = min(trap, r);
	}

	vec3 color;
	if (r <= FAR) {
		color = DEEP * 0.4 + COOL * 0.5 * smoothstep(0.0, 0.5, sqrt(trap)); // it never left
	} else {
		// Whole steps would give bands. How far beyond the limit the last
		// one went fills in the fraction.
		float n = steps - log2(0.5 * log2(r) / (0.5 * log2(FAR)));
		// The distance to the border, in pixels: thin parts of the set stay
		// thin lines instead of breaking into dots.
		float d = 0.5 * sqrt(r) * log(r) / max(spread, 1e-6) / px;
		float near = 1.0 - exp(-n / 14.0);
		color = mix(DEEP, COOL, near * near);
		float unit = min(resolution.x, resolution.y) / 400.0;
		color += WARM * (0.75 * exp(-d / (0.7 * unit)) + 0.35 * near * exp(-d / (5.0 * unit)));
	}
	color = 1.0 - exp(-1.6 * color);
	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0; // against banding
	gl_FragColor = vec4(color, 1.0);
}
