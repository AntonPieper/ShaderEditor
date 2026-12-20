#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// A clear pond, in four passes:
// 1. ground.frag  the pebbles, painted once by pebbles.frag and kept;
// 2. waves.frag   the height of the water, in cells of 12 pixels;
// 3. slopes.frag  how steep it is there, for this file to read;
// 4. this file    bends the ground by the slope and adds the light.
// Touch the water. Change first: BEND here, CALM in waves.frag.
#pragma se target fps=30
#pragma se input "ground.frag" filter=linear
uniform sampler2D pebbles;
#pragma se input "slopes.frag" filter=linear
uniform sampler2D slopes;

#include "../lib/noise.glsl"

uniform vec2 resolution; // size of the screen in pixels
uniform float time; // seconds since load

const float CELLS = 0.083333; // scale= of slopes.frag
const float BEND = 0.10; // how far the slope moves the ground

// The slopes between the cells, smooth also where one cell meets the
// next: four linear reads make a quadratic blend of 3 x 3 cells.
vec3 slope(vec2 uv) {
	vec2 h = 0.25 / floor(resolution * CELLS);
	return 0.25 * (texture2D(slopes, uv + h).rgb + texture2D(slopes, uv - h).rgb +
		texture2D(slopes, uv + vec2(h.x, -h.y)).rgb + texture2D(slopes, uv + vec2(-h.x, h.y)).rgb);
}

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	float unit = min(resolution.x, resolution.y);
	vec2 p = gl_FragCoord.xy / unit;

	vec3 s = slope(uv) * 2.0 - 1.0;
	// A breath of wind, so that the water is never quite still.
	float t = 6.2831853 * fract(time / 12.0);
	vec2 breeze = 0.035 * vec2(sin(7.0 * p.y + 3.0 * p.x + t), sin(8.0 * p.x - 4.0 * p.y - t));
	vec2 tilt = s.xy + breeze;

	vec3 color = texture2D(pebbles, uv + BEND * tilt * unit / resolution).rgb;
	// Crests gather the sunlight on the ground, hollows spread it.
	color *= 1.0 + 1.6 * clamp(-s.z, -0.4, 1.0);
	// The sky, mirrored where the water leans towards it.
	float glint = dot(tilt, vec2(-0.5, 0.85));
	color += vec3(0.50, 0.62, 0.68) * (0.35 * smoothstep(0.08, 0.5, glint) + 0.5 * smoothstep(0.35, 0.75, glint));

	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0;
	gl_FragColor = vec4(color, 1.0);
}
