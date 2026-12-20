#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The camera's picture, held still while a finger is down: then this
// pass draws its own picture of the frame before once more.
#pragma se input "view.frag" frame=previous
uniform sampler2D held;
uniform samplerExternalOES cameraBack;
uniform vec2 cameraAddent; // these two turn the picture upright;
uniform mat2 cameraOrientation; // both are 0 without the camera

uniform vec2 resolution; // size of the picture in pixels
uniform float time; // seconds since load
uniform int pointerCount; // fingers on the screen now, 0..10

// What there is to measure without the camera: soft colours that pass
// the cross slowly, pale above and deep below.
vec3 colors(vec2 uv) {
	vec3 turn = vec3(0.0, 0.33, 0.67) + 0.5 * uv.x + 0.25 * uv.y + 0.03 * time;
	return (0.5 + 0.35 * cos(6.2832 * turn)) * (0.6 + 0.6 * uv.y);
}

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	if (pointerCount > 0) {
		gl_FragColor = texture2D(held, uv);
	} else if (dot(cameraOrientation[0], cameraOrientation[0]) > 0.0) {
		gl_FragColor = vec4(texture2D(cameraBack, cameraAddent + uv * cameraOrientation).rgb, 1.0);
	} else {
		gl_FragColor = vec4(colors(uv), 1.0);
	}
}
