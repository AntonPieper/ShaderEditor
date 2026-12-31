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

	// How long it is, 0 where nobody knows; asked before anything is read,
	// and only with a seek after it. As the file says, but an MP3 is counted
	// through, as Android may only guess its length by its first frame, and
	// so is what does not say it.
	long micros();

	// The next piece is one at micros or before it.
	void seek(long micros);

	// Null where none is ready within some ms. Throws an
	// IllegalStateException when the decoder fails, or does not answer.
	@Nullable
	Piece read();

	void close();
}
