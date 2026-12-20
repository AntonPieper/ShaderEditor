#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Snow falling past dark firs, in five passes: sky.frag and
// forest.frag stand still, flakes.frag falls, settled.frag remembers
// how much snow lies where, and this file puts them together.
// Tilt the phone or turn the home screen's pages: what is near moves
// more. Sweep the snow off with a finger; it comes back in minutes.
#pragma se target fps=30
#pragma se input "sky.frag" filter=linear
uniform sampler2D sky;
#pragma se input "forest.frag" filter=linear
uniform sampler2D firs;
#pragma se input "settled.frag" filter=linear
uniform sampler2D settled;
#pragma se input "flakes.frag" filter=linear
uniform sampler2D flakes;

#include "../lib/noise.glsl"
#include "view.glsl"

uniform vec2 resolution; // size of the screen in pixels
uniform vec2 offset; // home screen page, x 0..1 from first to last
uniform vec3 gravity; // m/s^2 along the phone's axes; 0 without a sensor

const vec3 SNOW = vec3(0.50, 0.60, 0.74); // by the light of the sky
const vec3 NEAR = vec3(0.010, 0.018, 0.030); // a fir close by
const vec3 FAR = vec3(0.045, 0.070, 0.105); // one in the haze

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	float view = lean(resolution, offset, gravity);
	vec2 mid = shifted(uv, view, 0.35);
	vec2 near = shifted(uv, view, 1.0);

	vec3 color = texture2D(sky, shifted(uv, view, 0.1)).rgb;
	// How much snow lies here, 0..1: branches whose need for snow is
	// below that are white.
	float lies = texture2D(settled, near).r;
	float wood = texture2D(firs, mid).b;
	color = mix(color, FAR, smoothstep(0.15, 0.35, wood));
	color = mix(color, 0.36 * SNOW, smoothstep(0.65, 0.80, wood));
	vec2 branch = texture2D(firs, near).rg;
	float tree = smoothstep(0.35, 0.65, branch.x);
	color = mix(color, NEAR, tree);
	color = mix(color, 0.62 * SNOW, tree * smoothstep(0.0, 0.25, branch.y + lies - 1.0));

	// The drift along the lower edge, as high as snow has gathered.
	float unit = min(resolution.x, resolution.y);
	float x = near.x * resolution.x / unit;
	float top = (0.06 + 0.13 * lies + 0.02 * sin(4.0 * x + 1.0) + 0.008 * sin(11.0 * x)) * min(1.0, resolution.y / unit / 1.6);
	float deep = top - uv.y * resolution.y / unit;
	vec3 drift = SNOW * mix(0.75, 0.22, smoothstep(0.0, 0.2, deep));
	color = mix(color, drift, smoothstep(-0.003, 0.003, deep));

	color += texture2D(flakes, uv).r * vec3(0.72, 0.80, 0.92);
	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0;
	gl_FragColor = vec4(color, 1.0);
}
