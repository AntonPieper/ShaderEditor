package de.markusfisch.android.shadereditor.project;

import java.util.List;
import java.util.Locale;

/**
 * What the app found, as a kind and its values: a screen words it in the
 * reader's language (widget/SaidWords). Its English is what a log and the
 * code that reads a message go by.
 */
public record Said(Kind kind, List<String> values) {
	// The fix for a sampler without a provider in a project file.
	private static final String ATTACH = "#pragma se input \"path\"";
	private static final String PROVIDES = "Nothing provides %1$s, so it reads ";
	private static final String ASK = "; run this shader in the app once ";

	public enum Kind {
		UNSET_TYPE("%1$s is not set because its type does not fit; " +
				"the builtin is %2$s"),
		READS_ZERO(PROVIDES + "zero"),
		MEANT_ZERO(PROVIDES + "zero; did you mean %2$s?"),
		READS_BLACK(PROVIDES + "black"),
		MEANT_BLACK(PROVIDES + "black; did you mean %2$s?"),
		ATTACH_INPUT(PROVIDES + "black; attach an image to it with " + ATTACH),
		// In an included file, which may hold no directive (SPEC 3.1).
		MOVE_INPUT(PROVIDES + "black; move its declaration to %2$s and " +
				"attach an image there with " + ATTACH),
		ADD_TEXTURE(PROVIDES + "black; add a texture named %1$s"),
		MISSING_SEMICOLON("';' is missing after '%1$s'"),
		SHADERTOY_FORM("Shadertoy's form: this defines mainImage, not main"),
		SHADERTOY_PASS(
				"Shadertoy's form: this pass defines mainImage, not main"),
		CAMERA_PERMISSION("The camera permission is missing"),
		CAMERA_ASK("The camera permission is missing" + ASK + "to allow it"),
		NO_CAMERA("The camera is not available here"),
		// The value is what the system said, after ": ", or empty.
		FRONT_CAMERA("The front camera cannot be opened%1$s"),
		BACK_CAMERA("The back camera cannot be opened%1$s"),
		NOTIFICATIONS_OFF("Notification access is off" + ASK +
				"to turn it on"),
		MICROPHONE_ASK("The microphone may not record" + ASK + "to allow it"),
		MICROPHONE_PERMISSION("The microphone permission is missing"),
		// Why a wallpaper was not set.
		SNAPSHOT_HAS_ERRORS("the shader has errors; fix them first"),
		SNAPSHOT_TUNING("a number is being tuned; finish tuning first"),
		SNAPSHOT_NOT_MADE("the snapshot cannot be made"),
		// The path, and what the storage said.
		SNAPSHOT_NOT_COPIED("%1$s cannot be copied: %2$s"),
		SNAPSHOT_NOT_PUBLISHED("the snapshot cannot be published"),
		SNAPSHOT_NOT_REMOVED("the snapshot of the wallpaper cannot be removed"),
		// The file se ask names, which is then not asked.
		ASK_NO_PASS("%1$s is not a shader that can be read, so a tap here " +
				"saves and opens nothing"),
		ASK_SIZE("%1$s must draw one pixel in every frame, so a tap here " +
				"saves and opens nothing; write only #pragma se pass " +
				"size=1x1 in it"),
		// A reason that has no kind yet, as it was given.
		REASON("%1$s");

		private final String english;

		Kind(String english) {
			this.english = english;
		}
	}

	public static Said of(Kind kind, String... values) {
		return new Said(kind, List.of(values));
	}

	/** What message says, if it is a kind that has no values; else null. */
	static Said fixed(String message) {
		for (Kind kind : Kind.values()) {
			// A template is not what a kind with values says.
			if (kind.english.indexOf('%') < 0 &&
					message.equals(kind.english)) {
				return of(kind);
			}
		}
		return null;
	}

	public String english() {
		return String.format(Locale.ROOT, kind.english, values.toArray());
	}

	/** This without what a button says where one is offered. */
	public Said withoutFix() {
		return switch (kind) {
			case MEANT_ZERO -> of(Kind.READS_ZERO, values.get(0));
			case MEANT_BLACK, ATTACH_INPUT ->
					of(Kind.READS_BLACK, values.get(0));
			default -> this;
		};
	}
}
