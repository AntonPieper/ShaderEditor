/// What several files have to agree on: the garden, its grooves and its
/// stones. The garden is one unit wide, 0,0 is its middle.

const vec2 GARDEN = vec2(1.0, 13.0 / 6.0); // as 540x1170, see sand.frag
const float GROOVE = 0.028; // from one groove to the next
const float RAKE = 0.098; // half the width of the rake: seven grooves

// Four stones: where they lie, from -1 to 1 across the garden, how large
// and how flat.
const vec4 STONES[4] = vec4[4](
	vec4(-0.38, 0.40, 0.150, 0.72), vec4(-0.02, 0.33, 0.070, 0.80),
	vec4(0.52, -0.12, 0.105, 0.85), vec4(-0.50, -0.46, 0.060, 0.70));

// A place on stone i: length 1 is its rim.
vec2 onStone(vec2 p, int i) {
	vec4 s = STONES[i];
	float turned = 0.5 + 1.7 * float(i);
	vec2 q = p - s.xy * 0.5 * GARDEN;
	q = mat2(cos(turned), -sin(turned), sin(turned), cos(turned)) * q;
	return q / (s.z * vec2(1.0, s.w));
}

// How steep the sand is `u` away from the middle of a groove, -1..1.
float groove(float u) {
	return sin(6.2831853 * u / GROOVE);
}

// How much of the garden a picture of this size shows: it fills the
// picture, and what is left over is cut off.
vec2 shown(vec2 picture) {
	return picture / max(picture.x / GARDEN.x, picture.y / GARDEN.y);
}
