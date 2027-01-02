#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// #night #city #water

// A city over a river, at the hour it is now. Every window has an evening of
// its own: a time the light goes on and a time it goes off. Nothing here
// reads `time`, only the clock and the home screen page.
// Change first: the sliders in Adjust.
// 30 pictures a second are for the swipe.
#pragma se pass fps=30

#include <noise/noise.glsl>
#include "houses.glsl"

uniform vec2 resolution; // size of the surface in pixels
uniform vec2 offset; // home screen page, x 0..1; 0 outside a live wallpaper
uniform vec3 daytime; // hour 0..23, minute 0..59, second 0..59

// The water line, as a share of half the height.
#pragma se control "Water line" min=-0.7 max=-0.15
const float SHORE = -0.42;

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / unit;
	float px = 0.7 / unit;
	float top = 0.5 * resolution.y / unit;
	float hour = daytime.x + daytime.y / 60.0 + daytime.z / 3600.0;

	// The water shows the town upside down, pulled sideways by the ripples.
	float y = p.y - SHORE * top;
	float depth = max(-y, 0.0);
	if (y < 0.0) {
		float ripple = valueNoise(vec2(4.0 * p.x, 150.0 * depth / (0.3 + depth))) - 0.5;
		p.x += 0.015 * ripple * smoothstep(0.0, 0.1, depth);
		y = 1.1 * depth * (1.0 + 0.16 * ripple);
	}

	// The sky by the height of the sun: -1 midnight, 0 at 6 and 18, 1 noon.
	float sun = sin((hour - 6.0) / 12.0 * 3.1415927);
	float day = smoothstep(-0.12, 0.4, sun);
	float dusk = exp(-sun * sun / 0.05);
	float up = clamp(y / (1.4 * top), 0.0, 1.0);
	vec3 low = mix(vec3(0.23, 0.15, 0.17), vec3(0.56, 0.68, 0.76), day);
	low = mix(low, hour < 12.0 ? vec3(0.86, 0.58, 0.50) : vec3(0.92, 0.46, 0.26), 0.85 * dusk);
	vec3 high = mix(vec3(0.014, 0.018, 0.05), vec3(0.16, 0.33, 0.52), day);
	high = mix(high, vec3(0.13, 0.13, 0.28), 0.8 * dusk);
	vec3 color = mix(low, high, pow(up, 0.6));
	vec3 air = mix(color, low, 0.45); // the mist between the rows
	vec3 wall = mix(vec3(0.016, 0.018, 0.030), vec3(0.17, 0.20, 0.24), day);
	wall = mix(wall, vec3(0.09, 0.06, 0.10), 0.6 * dusk);
	// Near rows move further with the page: that is the depth. From the
	// front to the back, and no further than to a house that hides the rest:
	// that saves half of the work.
	float page = offset.x - 0.5;
	float s = 0.4 + 0.55 * top;
	vec4 near = row(vec2(p.x + 0.22 * page, y), 3.0, 0.150, 0.40 * s, 0.08, wall, air, hour, px);
	if (near.a < 1.0) {
		vec4 middle = row(vec2(p.x + 0.10 * page, y), 2.0, 0.115, 0.72 * s, 0.42, wall, air, hour, px);
		if (middle.a < 1.0) {
			vec4 far = row(vec2(p.x + 0.04 * page, y), 1.0, 0.085, 0.95 * s, 0.75, wall, air, hour, px);
			if (far.a < 1.0) {
				// Thin cloud, lit by the day from above and by the town from below.
				float cloud = smoothstep(0.45, 0.95, fbm(vec2(1.1 * p.x + 0.05 * offset.x + 4.0, 4.5 * y + 1.2 * p.x)));
				color = mix(color, low * 1.12, 0.5 * cloud * (1.0 - smoothstep(0.3, 1.0, up)));
			}
			color = mix(color, far.rgb, far.a);
		}
		color = mix(color, middle.rgb, middle.a);
	}
	color = mix(color, near.rgb, near.a);

	if (depth > 0.0) {
		color *= mix(0.62, 0.18, smoothstep(0.0, 0.9 * top, depth));
	}
	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0;
	gl_FragColor = vec4(color, 1.0);
}
