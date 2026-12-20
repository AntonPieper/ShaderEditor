package de.markusfisch.android.shadereditor.hardware;

// One object for everybody who holds it: made for the first, ended with
// the last.
abstract class Shared<T> {
	private T value;
	private int holders;

	abstract T create();

	abstract void end(T value);

	synchronized T acquire() {
		if (holders++ == 0) {
			value = create();
		}
		return value;
	}

	synchronized void release() {
		if (--holders == 0) {
			end(value);
			value = null;
		}
	}
}
