package de.markusfisch.android.shadereditor.project;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Add to shader, Microphone or Sound, Notes: the notes of the bundled
 * library {@value #LIBRARY}, which is added to the project as any library
 * is, and the line that reads them.
 */
public final class MicrophoneNotes {
	public static final String LIBRARY = "spectrum";
	public static final String PASS = "notes.frag";
	public static final String SOUND_PASS = "notes-sound.frag";

	private MicrophoneNotes() {
	}

	/** The lines Samples adds for a word of #pragma se input. */
	@NonNull
	public static String samples(@NonNull String word) {
		return "#pragma se input " + word +
				"\nuniform highp sampler2D samples;";
	}

	/**
	 * What Notes asks for, for that word, with the path as a shader
	 * beside lib/ says it.
	 */
	@NonNull
	public static String notes(@NonNull String word) {
		return "#pragma se input \"" + path(HostDirective.SOUND.equals(word)
				? SOUND_PASS : PASS) + "\" filter=linear\n" +
				"uniform sampler2D notes;";
	}

	/** The pass of the library statement asks for, or null for none. */
	@Nullable
	public static String asked(@NonNull String statement) {
		for (String pass : new String[]{PASS, SOUND_PASS}) {
			if (statement.startsWith("#pragma se input \"" + path(pass) + "\"")) {
				return pass;
			}
		}
		return null;
	}

	/**
	 * statement as it stands in the file edited, whose project has the
	 * pass at pass.
	 */
	@NonNull
	public static String placed(@NonNull String statement,
			@NonNull ProjectPath edited, @NonNull ProjectPath pass) {
		return statement.replace("\"" + path(asked(statement)) + "\"",
				"\"" + edited.relative(pass) + "\"");
	}

	private static String path(String pass) {
		return "lib/" + LIBRARY + "/" + pass;
	}
}
