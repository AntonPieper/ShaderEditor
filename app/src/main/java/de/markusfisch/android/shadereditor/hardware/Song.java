package de.markusfisch.android.shadereditor.hardware;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;

// A sound file as it is decoded, a piece at a time. One thread.
public interface Song {
	/** The most minutes it may last. */
	int MOST_MINUTES = 15;

	interface Opener {
		// Throws an IllegalStateException where it may play later: others
		// hold what a decoder needs.
		@NonNull
		Song open(@NonNull byte[] file) throws Unplayable;
	}

	// codec is what this device has no decoder for, or null: it finds no
	// sound in the file.
	final class Unplayable extends IOException {
		@Nullable
		public final String codec;

		public Unplayable(@Nullable String codec, @Nullable Throwable cause) {
			super(codec, cause);
			this.codec = codec;
		}
	}

	// Pairs of left and right at rate a second, the first of them micros
	// into the song. Without any the song is over.
	record Piece(@NonNull float[] pairs, int rate, long micros) {
		public static final Piece END = new Piece(new float[0], 1, 0);
	}

	// How long it is, as the file says, 0 where it does not. An MP3 that
	// does not is counted through, as Android only guesses by its first
	// frame.
	long micros();

	// The next piece is one at micros or before it.
	void seek(long micros);

	// Null where none is ready within some ms. Throws an
	// IllegalStateException when the decoder fails, or does not answer.
	@Nullable
	Piece read();

	void close();
}
