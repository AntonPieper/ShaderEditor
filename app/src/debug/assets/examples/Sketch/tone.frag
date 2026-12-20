#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// How bright the picture is, at half size: what the pencil draws from.
// A camera gives about 30 pictures a second, so more would be in vain.
#pragma se target scale=0.5 fps=30
#include "still life.glsl"

uniform vec2 resolution; // size of this picture in pixels
uniform samplerExternalOES cameraBack; // the back camera
uniform vec2 cameraAddent; // these two turn the camera's picture upright;
uniform mat2 cameraOrientation; // both are 0 without the camera

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	float bright;
	if (dot(cameraOrientation[0], cameraOrientation[0]) > 0.0) {
		vec3 c = texture2D(cameraBack, cameraAddent + uv * cameraOrientation).rgb;
		bright = dot(c, vec3(0.3, 0.59, 0.11)); // as bright as the eye sees them
	} else {
		bright = stillLife((gl_FragCoord.xy - 0.5 * resolution) / min(resolution.x, resolution.y));
	}
	gl_FragColor = vec4(vec3(bright), 1.0);
}
