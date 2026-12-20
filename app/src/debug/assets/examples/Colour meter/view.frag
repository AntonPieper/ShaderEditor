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
uniform vec2 cameraAddent; // these two turn the picture upright
uniform mat2 cameraOrientation;

uniform vec2 resolution; // size of the picture in pixels
uniform int pointerCount; // fingers on the screen now, 0..10

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	gl_FragColor = pointerCount > 0
		? texture2D(held, uv)
		: vec4(texture2D(cameraBack, cameraAddent + uv * cameraOrientation).rgb, 1.0);
}
