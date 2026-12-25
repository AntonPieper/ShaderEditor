package de.markusfisch.android.shadereditor.project;

import java.util.Arrays;

/**
 * Which picture a row shows, without its bytes: those are read when it is
 * drawn. Two are equal where they show the same.
 */
public interface Shot {
	/** The picture, or null where it is gone. Off the main thread. */
	byte[] read();

	/** One whose bytes are here already, as from a database; null of none. */
	static Shot of(byte[] png) {
		return png != null && png.length > 0 ? new Bytes(png) : null;
	}

	/** See {@link #of}. */
	record Bytes(byte[] png) implements Shot {
		@Override
		public byte[] read() {
			return png;
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof Bytes bytes &&
					Arrays.equals(png, bytes.png);
		}

		@Override
		public int hashCode() {
			return Arrays.hashCode(png);
		}
	}
}
