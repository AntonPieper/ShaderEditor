#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// #3D #sky #cubemap

uniform vec2 resolution; // size of the surface in pixels
uniform mat3 rotationMatrix; // screen to world (x east, y north, z up); 0 without sensors

// The sky is a picture: the six faces of a cube around the viewer, side
// by side in one strip (+x, -x, +y, -y, +z, -z). Declared as samplerCube,
// it is read by a direction instead of a position: textureCube returns
// what lies that way. tools/examples/sky.py draws it: early morning on a
// lake, the sun in the east, the moon in the west, a snowy peak in the
// north.
#pragma se input "textures/sky.png"
uniform samplerCube sky;

// Cosine and sine of that lift.
const vec2 LIFT = vec2(0.7071, 0.7071);

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / unit;

	// Read. Without sensors, look north with the phone held to read.
	mat3 view = dot(rotationMatrix[2], rotationMatrix[2]) > 0.5 ? rotationMatrix
		: mat3(1.0, 0.0, 0.0, 0.0, 0.7071, 0.7071, 0.0, -0.7071, 0.7071);

	// Shape. The ray from the eye through this pixel. A phone held to
	// read is tilted back by about 45 degrees and would look at the
	// ground, so the ray is lifted by as much: there, you look ahead.
	vec3 ray = vec3(p.x, LIFT.x * p.y + LIFT.y, LIFT.y * p.y - LIFT.x);
	// Turned into the world, so the sky stays put as you turn.
	vec3 dir = view * ray;

	// Draw what lies in that direction. Its length does not matter.
	vec3 color = textureCube(sky, dir).rgb;

	// A little noise against bands in the smooth sky.
	color += (fract(sin(dot(gl_FragCoord.xy, vec2(27.17, 91.31))) * 41231.7) - 0.5) / 255.0;
	gl_FragColor = vec4(color, 1.0);
}
