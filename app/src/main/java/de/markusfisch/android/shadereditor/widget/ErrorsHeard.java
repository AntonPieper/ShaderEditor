package de.markusfisch.android.shadereditor.widget;

// What a screen reader hears of the errors of the results: their number,
// when it is not the one it heard last. A message that changes while the
// number stays is not said, as typing a word changes it after every key.
final class ErrorsHeard {
	// The number heard last, 0 for no errors.
	private int heard;
	// The number held until a jump has landed, or -1.
	private int held = -1;

	// Returns the number to say now, or -1 for nothing. With hold, a new
	// number waits for held() instead.
	int result(int count, boolean hold) {
		held = -1;
		if (count == heard) {
			return -1;
		}
		if (hold) {
			held = count;
			return -1;
		}
		heard = count;
		return count;
	}

	// Returns the number held, or -1; heard when said is true.
	int held(boolean said) {
		int count = held;
		held = -1;
		if (said && count >= 0) {
			heard = count;
		}
		return count;
	}

	// Nothing is heard, as while no service listens.
	void clear() {
		heard = 0;
		held = -1;
	}
}
