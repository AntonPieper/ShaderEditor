#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// #3D #parallax #landscape

// A box behind the glass, with a paper landscape in it. Tilt the phone
// and look around the corner. Change DEPTH and REACH first.
const float DEPTH = 0.9; // how deep the box is; 1 is the screen's short side
const float REACH = 2.2; // how far a tilt moves your eye sideways
const float EYE = 2.4; // how far your eye is from the glass
const float SETTLE = 2.5; // seconds until a new way to hold it is the middle
const vec3 NEAR = vec3(0.07, 0.13, 0.22); // the paper of the nearest sheet,
const vec3 MIDDLE = vec3(0.50, 0.24, 0.33); // of those between
const vec3 FAR = vec3(0.96, 0.60, 0.38); // and of the farthest
const vec3 LAMP = vec3(1.0, 0.76, 0.48); // the light around the moon

uniform vec2 resolution; // size of the surface in pixels
uniform mat3 rotationMatrix; // screen to world (z up); 0 without sensors
uniform float timeDelta; // seconds since the frame before
#pragma se input self frame=previous
uniform sampler2D before; // this picture, a frame ago

// Which way is up, seen from the screen, is the bottom row of the matrix.
// The way the hand has lately held the phone is the up it had on average.
// It is kept from frame to frame in three pixels in the lower left corner,
// one for each axis. 8 bits are too coarse for a slow average, so red
// holds the value and green what is left of it, in steps 255 times finer.
float unpack(vec2 c) {
	return (c.x + c.y / 255.0) * 2.0 - 1.0;
}

vec2 pack(float v) {
	float x = clamp(0.5 + 0.5 * v, 0.0, 1.0) * 255.0;
	return vec2(floor(x) / 255.0, fract(x));
}

vec4 kept(float i) {
	return texture2D(before, vec2(i + 0.5, 0.5) / resolution);
}

float hash(vec2 p) {
	return fract(sin(dot(p, vec2(27.17, 91.31))) * 41231.7);
}

// The edge of a sheet of paper hills: their height at x.
float hill(float x, float seed) {
	return 0.6 * sin(2.3 * x + seed) + 0.4 * sin(5.1 * x + 2.3 * seed);
}

// Fir trees standing on that edge: how far a point is above the paper.
// `teeth` is how far the branches stick out; a soft shadow has none.
float sheet(vec2 q, float base, float seed, float trees, float teeth) {
	float ground = q.y - base - 0.06 * hill(q.x, seed);
	if (abs(ground) > trees + 0.1) {
		return ground; // far from the trees, which cost the most
	}
	float cell = floor(q.x / 0.13);
	float at = (cell + 0.4 + 0.2 * hash(vec2(cell, seed))) * 0.13;
	float tall = trees * (0.45 + 0.55 * hash(vec2(seed, cell)));
	float up = (q.y - base - 0.06 * hill(at, seed)) / tall;
	// Narrower towards the top, in three steps.
	float wide = 0.16 * (1.0 - up) + teeth * (1.0 - fract(min(3.0 * up, 2.99)) - up);
	float tree = max(abs(q.x - at) - tall * wide, (up - 1.0) * tall);
	return min(ground, tree);
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / unit;
	vec2 wall = 0.5 * resolution / unit;

	// Read. Without sensors the matrix is 0, and the eye stays in front.
	vec3 up = vec3(rotationMatrix[0].z, rotationMatrix[1].z, rotationMatrix[2].z);
	vec3 rest = vec3(unpack(kept(0.0).xy), unpack(kept(1.0).xy), unpack(kept(2.0).xy));
	if (kept(0.0).b < 0.5) {
		rest = up; // nothing kept yet: however it is held now is the middle
	}
	rest = mix(rest, up, 1.0 - exp(-timeDelta / SETTLE));

	// Shape. The cross product is the axis the phone was turned about, as
	// long as the sine of the angle. Your eye moves at right angles to it.
	vec3 turn = cross(rest, up);
	vec2 eye = REACH * vec2(turn.y, -turn.x);
	eye /= max(1.0, length(eye) / 1.1);

	// Draw. The ray from the eye through this pixel moves sideways by
	// `slope` for each step into the box. It ends on the back or on the
	// wall it meets first.
	vec2 slope = (p - eye) / EYE;
	vec2 hit = (wall * sign(slope) - p) / (slope + 1e-5 * sign(slope) + 1e-9);
	float z = min(DEPTH, min(hit.x, hit.y));
	vec2 q = p + slope * z;
	vec2 moon = vec2(0.14, 0.36 * wall.y);
	float lamp = exp(-2.2 * length(q - moon) - 2.0 * (DEPTH - z));
	vec3 color = mix(vec3(0.20, 0.19, 0.33), LAMP, lamp);
	if (z < DEPTH) {
		// A wall, darker towards the glass; the floor is the lightest.
		float side = hit.x < hit.y ? 0.85 : slope.y < 0.0 ? 1.0 : 0.6;
		color = side * mix(vec3(0.46, 0.29, 0.21), LAMP, 0.6 * lamp) * (0.3 + 0.7 * z / DEPTH);
	} else {
		float d = length(q - moon) - 0.13;
		color = mix(color, vec3(1.0, 0.93, 0.78), 1.0 - smoothstep(0.0, 0.004, d));
	}

	// Four sheets, the nearest first, so that what they hide need not be
	// drawn. Each throws a soft shadow on all that is behind it, away
	// from a light at the upper left.
	vec3 front = vec3(0.0);
	float shade = 1.0; // the light the sheets so far let through
	float open = 1.0; // how much one still sees past them, 1 or 0 but at edges
	for (int i = 3; i >= 0; --i) {
		float near = float(i) / 3.0;
		float at = DEPTH * (0.8 - 0.65 * near);
		if (at > z) {
			continue; // the wall is in front of this part of the sheet
		}
		vec2 s = p + slope * at;
		float base = wall.y * (-0.05 - 0.6 * near);
		float seed = 2.0 + 3.7 * float(i);
		float trees = 0.16 + 0.16 * near;
		float d = sheet(s, base, seed, trees, 0.07);
		vec3 tint = near < 0.5 ? mix(FAR, MIDDLE, 2.0 * near) : mix(MIDDLE, NEAR, 2.0 * near - 1.0);
		tint *= 0.75 + 0.25 * smoothstep(-0.5, 0.0, d);
		tint *= 1.0 + 0.5 * smoothstep(-0.012, 0.0, d);
		float paper = 1.0 - smoothstep(0.0, 1.5 / unit, d);
		front += open * paper * shade * tint;
		open *= 1.0 - paper;
		if (open < 0.01) {
			break;
		}
		float shadow = sheet(s + vec2(-0.03, 0.03), base, seed, trees, 0.0);
		shade *= 0.55 + 0.45 * smoothstep(-0.02, 0.05, shadow);
	}
	color = front + open * shade * color;

	color += (hash(gl_FragCoord.xy) - 0.5) / 255.0;
	gl_FragColor = vec4(color, 1.0);

	// Keep the average for the next frame; blue says that there is one.
	if (gl_FragCoord.y < 1.0 && gl_FragCoord.x < 3.0) {
		float v = gl_FragCoord.x < 1.0 ? rest.x : gl_FragCoord.x < 2.0 ? rest.y : rest.z;
		gl_FragColor = vec4(pack(v), step(0.5, dot(up, up)), 1.0);
	}
}
