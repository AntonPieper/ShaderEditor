#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// The first ink: soft clouds, so that the paper is never blank.
///
/// Drawn once at the start and on every restart, at full size, and stretched
/// over `ink.frag`'s picture, whatever size that has. Alpha is the amount.

#include <noise/noise.glsl>
#include <color/color.glsl>

uniform vec2 resolution; // size of this pass's picture in pixels

void main(void) {
	vec2 p = gl_FragCoord.xy / min(resolution.x, resolution.y);
	float cloud = smoothstep(0.45, 0.75, fbm(2.5 * p));
	vec3 hue = palette(0.4 * fbm(p + 7.0), vec3(0.5), vec3(0.4), vec3(1.0),
		vec3(0.0, 0.25, 0.5));
	gl_FragColor = vec4(hue, 0.8 * cloud);
}
