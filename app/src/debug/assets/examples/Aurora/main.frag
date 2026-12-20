#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Northern lights over a dark ridge and a still lake. The curtains are soft
// and come from curtains.frag at a quarter of the size; scene.frag has what
// must be sharp but never moves. Only the lake is made here.
// Change first: GLOW, and SWAY in curtains.frag.
#pragma se target fps=12
#pragma se input "curtains.frag" filter=linear
uniform sampler2D curtains;
#pragma se input "scene.frag" filter=linear
uniform sampler2D scene;

#include "../lib/noise.glsl"
#include "shore.glsl"

uniform vec2 resolution; // size of the surface in pixels

const float GLOW = 1.0; // strength of the aurora

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	float shore = 0.5 * SHORE + 0.5;
	float bright = 1.0;
	if (uv.y < shore) {
		// The lake shows what is as far above the shore as this is below
		// it, drawn out a little by the ripples; the nearer to us, the
		// less of the sky it gives back.
		float depth = shore - uv.y;
		float unit = min(resolution.x, resolution.y);
		float ripple = valueNoise(vec2(5.0 * gl_FragCoord.x / unit, 60.0 * depth / (0.09 + depth))) - 0.5;
		uv.y = shore + depth * (1.35 + 0.12 * ripple);
		uv.x += 0.02 * ripple * smoothstep(0.0, 0.05, depth) * unit / resolution.x;
		bright = mix(0.6, 0.2, smoothstep(0.0, 0.22, depth));
	}

	vec4 still = texture2D(scene, uv);
	vec3 light = texture2D(curtains, uv).rgb;
	vec3 color = still.rgb + GLOW * light * light; // it was stored as a root
	color = mix(color, vec3(0.004, 0.011, 0.013), still.a) * bright;

	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0;
	gl_FragColor = vec4(color, 1.0);
}
