#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Where the brightness jumps, a pencil draws an outline. Two rows and
// two columns around the pixel are compared (Sobel's operator).
#pragma se target scale=0.5 fps=30
#pragma se input "tone.frag" filter=linear
uniform sampler2D tone;

uniform vec2 resolution; // size of this picture in pixels

float at(float x, float y) {
	// A step as wide at every size of the screen.
	float e = min(resolution.x, resolution.y) / 400.0;
	return texture2D(tone, (gl_FragCoord.xy + e * vec2(x, y)) / resolution).r;
}

void main(void) {
	float right = at(1.0, -1.0) + 2.0 * at(1.0, 0.0) + at(1.0, 1.0);
	float left = at(-1.0, -1.0) + 2.0 * at(-1.0, 0.0) + at(-1.0, 1.0);
	float top = at(-1.0, 1.0) + 2.0 * at(0.0, 1.0) + at(1.0, 1.0);
	float bottom = at(-1.0, -1.0) + 2.0 * at(0.0, -1.0) + at(1.0, -1.0);
	float edge = length(vec2(right - left, top - bottom));
	gl_FragColor = vec4(vec3(smoothstep(0.15, 1.0, edge)), 1.0);
}
