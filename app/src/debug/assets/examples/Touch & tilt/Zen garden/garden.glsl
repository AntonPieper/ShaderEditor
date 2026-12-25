/// What several files have to agree on: the grooves, the stones and the
/// buttons. Places are in units of the picture's short side, 0,0 in its
/// middle; `edge` is its upper right corner.

const float GROOVE = 0.028; // from one groove to the next
const float RAKE = 0.098; // half the width of the rake: seven grooves

// Four stones: where they lie, as a share of `edge`, how large and how flat.
const vec4 STONES[4] = vec4[4](
	vec4(-0.38, 0.40, 0.150, 0.72), vec4(-0.02, 0.33, 0.070, 0.80),
	vec4(0.52, -0.12, 0.105, 0.85), vec4(-0.50, -0.46, 0.060, 0.70));

// A place on stone i: length 1 is its rim.
vec2 onStone(vec2 p, vec2 edge, int i) {
	vec4 s = STONES[i];
	float turned = 0.5 + 1.7 * float(i);
	vec2 q = p - s.xy * edge;
	q = mat2(cos(turned), -sin(turned), sin(turned), cos(turned)) * q;
	return q / (s.z * vec2(1.0, s.w));
}

// How steep the sand is `u` away from the middle of a groove, -1..1.
float groove(float u) {
	return sin(6.2831853 * u / GROOVE);
}

const float BUTTON = 0.075; // how large a button is

// The middle of the button for Save (-1) or Open (1).
vec2 button(float side, vec2 edge) {
	return vec2(side * 0.13, 0.28 - edge.y);
}
