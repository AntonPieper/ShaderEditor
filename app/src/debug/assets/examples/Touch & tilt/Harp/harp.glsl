/// What the picture and its sound agree on: where the strings hang and how
/// they are tuned.

const int STRINGS = 12;

// Half tones up or down. Here, as the picture has to listen for the same.
#pragma se control "Tuning" min=-7 max=7
const int TUNING = 0;

// Where string i hangs, 0 the left side of the picture, 1 the right.
float place(int i) {
	return 0.115 + 0.07 * float(i);
}

// How often it swings a second. Five notes an octave, from C: whatever two
// of them sound together, it is never wrong.
float pitch(int i) {
	const float NOTES[5] = float[5](0.0, 2.0, 4.0, 7.0, 9.0);
	return 261.63 * exp2(float(i / 5) + (NOTES[i % 5] + float(TUNING)) / 12.0);
}
