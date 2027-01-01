#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// A photo of 1024 x 768 in three layers. It fills the screen upright and on
// its side with the lighthouse in sight, and the layers shift slowly.
#include <photo/photo.glsl>
#pragma se input "back.frag" filter=linear
uniform sampler2D back;
#pragma se input "hills.frag" filter=linear
uniform sampler2D hills;
#pragma se input "tower.frag" filter=linear
uniform sampler2D tower;
uniform vec2 resolution;
uniform float time;

const vec2 SIZE = vec2(1024.0, 768.0);
// What matters in the photo, and the furthest a layer is moved.
const vec2 KEEP = vec2(0.53, 0.5);
const float ROOM = 0.05;
// Where tower.frag was cut out: left, bottom, width, height.
const vec4 PART = vec4(384.0, 0.0, 320.0, 480.0) / vec4(1024.0, 768.0, 1024.0, 768.0);
// The lamp, in the photo's pixels.
const vec2 LAMP = vec2(544.0, 386.0);

vec2 layer(vec2 shift) {
	return layerAt(gl_FragCoord.xy, resolution, SIZE, KEEP, shift, ROOM);
}

void main(void) {
	// As if one looked around: what is near moves most.
	vec2 shift = ROOM * vec2(sin(0.5 * time), 0.4 * sin(0.37 * time));
	vec3 color = texture2D(back, layer(0.1 * shift)).rgb;
	vec4 hill = texture2D(hills, layer(0.4 * shift));
	// Our layers hold their colour times alpha. Of a PNG, whose colour is not, it
	// would be mix(color, hill.rgb, hill.a).
	color = color * (1.0 - hill.a) + hill.rgb;
	vec2 at = layer(shift);
	vec3 cut = cutAt(at, PART);
	vec4 near = texture2D(tower, cut.xy) * cut.z;
	color = color * (1.0 - near.a) + near.rgb;

	// The lamp is drawn into the photo, its edge one pixel of the screen wide.
	float far = length(at * SIZE - LAMP), lit = 0.6 + 0.4 * sin(1.5 * time);
	float disc = clamp(0.5 - (far - 9.0) * photoScale(resolution, SIZE, ROOM), 0.0, 1.0);
	color += lit * vec3(1.0, 0.75, 0.4) * 0.6 * exp(-far / 28.0);
	gl_FragColor = vec4(mix(color, vec3(1.0, 0.95, 0.8), disc), 1.0);
}
