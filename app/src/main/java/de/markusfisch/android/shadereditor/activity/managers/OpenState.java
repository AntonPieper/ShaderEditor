package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.navigation.OpenedFrom;

/**
 * What the main screen has open where the shaders are files, as kept
 * when the screen is made again: the one thing written for it, and the
 * one thing a start reads to come back to the same state. A file is
 * told by the session of its folder and its path, whatever folder it is
 * in. tapped: opened by a tap that is not settled yet; shader and
 * modified: a database shader and whether it has unsaved changes. from:
 * the list the file was opened from, or null.
 */
public record OpenState(@NonNull Kind kind, @Nullable String key,
		@Nullable String path, boolean single, boolean tapped, float quality,
		long shader, boolean modified, @Nullable OpenedFrom from,
		@Nullable String title) {
	public enum Kind {
		// No file, no shader, and the screen says so.
		NOTHING,
		// The start has not shown a file yet.
		STARTING,
		// As STARTING, and the screen says that the shaders move.
		MOVING,
		FILE,
		// A shader of the database that was not moved.
		NOT_MOVED
	}

	public static final OpenState NOTHING = new OpenState(Kind.NOTHING, null,
			null, false, false, 1f, 0, false, null, null);
	public static final OpenState STARTING = new OpenState(Kind.STARTING,
			null, null, false, false, 1f, 0, false, null, null);
	public static final OpenState MOVING = new OpenState(Kind.MOVING, null,
			null, false, false, 1f, 0, false, null, null);

	@NonNull
	public static OpenState file(@NonNull String key, @NonNull String path,
			boolean single, float quality) {
		return new OpenState(Kind.FILE, key, path, single, false, quality, 0,
				false, null, null);
	}

	// Whether it runs is decided again where it comes back.
	@NonNull
	public OpenState undecided() {
		return new OpenState(kind, key, path, single, true, quality, shader,
				modified, from, title);
	}

	// The same file, opened from list.
	@NonNull
	public OpenState from(@Nullable OpenedFrom list) {
		return new OpenState(kind, key, path, single, tapped, quality, shader,
				modified, list, title);
	}

	@NonNull
	public static OpenState notMoved(long shader, @NonNull String title,
			float quality, boolean modified) {
		return new OpenState(Kind.NOT_MOVED, null, null, false, false,
				quality, shader, modified, null, title);
	}

	// The start had not come to show a file yet.
	public boolean showsLibrary() {
		return kind == Kind.STARTING || kind == Kind.MOVING;
	}

	public boolean isFile() {
		return kind == Kind.FILE;
	}

	@NonNull
	public String encode() {
		// One field a line, the title last: it alone may hold a line end.
		return kind.name() + "\n" + (key != null ? key : "") + "\n" +
				(path != null ? path : "") + "\n" + single + "\n" + tapped +
				"\n" + quality + "\n" + shader + "\n" + modified + "\n" +
				OpenedFrom.encode(from) + "\n" + (title != null ? title : "");
	}

	// For a text that is none, or says nothing a screen can come back to,
	// the start shows what the library shows, as a cold start.
	@NonNull
	public static OpenState decode(@Nullable String text) {
		String[] fields = text != null ? text.split("\n", 10) : new String[0];
		if (fields.length != 10) {
			return STARTING;
		}
		try {
			Kind kind = Kind.valueOf(fields[0]);
			OpenState state = new OpenState(kind,
					fields[1].isEmpty() ? null : fields[1],
					fields[2].isEmpty() ? null : fields[2],
					Boolean.parseBoolean(fields[3]),
					Boolean.parseBoolean(fields[4]),
					Float.parseFloat(fields[5]),
					Long.parseLong(fields[6]),
					Boolean.parseBoolean(fields[7]),
					OpenedFrom.decode(fields[8]),
					fields[9]);
			return state.isFile() && (state.key == null ||
					state.path == null) ||
					kind == Kind.NOT_MOVED && state.shader <= 0
					? STARTING
					: state;
		} catch (IllegalArgumentException e) {
			return STARTING;
		}
	}
}
