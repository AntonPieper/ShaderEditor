#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Step 2: keep what is bright, at a sixteenth of the width and height:
// 1/256 of the pixels to blur. The glow is soft, so nothing is lost.
#pragma se target scale=0.0625
// filter=linear makes each read below the mean of 2 x 2 pixels.
#pragma se input "scene.frag" filter=linear
uniform sampler2D scene;

// What is darker than FROM does not glow; from FULL on all of it does.
// They lie below 1 because that is the brightest a pixel can be.
const float FROM = 0.45;
const float FULL = 0.85;

uniform vec2 resolution; // size of this pass's picture in pixels

void main(void) {
	// One pixel here covers 16 x 16 of the scene: 4 x 4 reads spread over
	// them, so that a small light does not flicker as it moves.
	vec3 sum = vec3(0.0);
	for (int y = 0; y < 4; ++y) {
		for (int x = 0; x < 4; ++x) {
			vec2 offset = (vec2(float(x), float(y)) - 1.5) / 4.0;
			vec3 color = texture2D(scene, (gl_FragCoord.xy + offset) / resolution).rgb;
			float brightness = max(color.r, max(color.g, color.b));
			sum += color * smoothstep(FROM, FULL, brightness);
		}
	}
	// The square root: blur.glsl says why.
	gl_FragColor = vec4(sqrt(sum / 16.0), 1.0);
}
