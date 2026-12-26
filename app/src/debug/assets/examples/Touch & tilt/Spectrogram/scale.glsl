// Where things stand: hertz upwards, seconds to the left, keys at the right.

const float LOW = 55.0, HIGH = 12000.0; // hertz at the bottom and the top
const float SECONDS = 6.0; // how far back the left edge is, at most 8

float unit; // the height of a digit, in pixels
float foot, keys; // where the numbers below end and the piano begins
float low, tall; // the place at the bottom, and pixels for a place of 1

void measure(vec2 resolution) {
	unit = min(resolution.x, resolution.y) / 32.0;
	foot = 2.4 * unit;
	keys = resolution.x - 3.6 * unit;
	low = placeOf(LOW);
	tall = (resolution.y - foot) / (placeOf(HIGH) - low);
}

float placeAt(float y) {
	return low + (y - foot) / tall;
}

float heightOf(float hertz) {
	return foot + (placeOf(hertz) - low) * tall;
}
