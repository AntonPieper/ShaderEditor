package de.markusfisch.android.shadereditor.project;

import androidx.annotation.NonNull;

import java.nio.charset.StandardCharsets;

import de.markusfisch.android.shadereditor.project.AppTextures.Brought;

/**
 * Add input, Microphone, Notes: the pass that turns the samples into
 * notes, {@value #PASS}, and the library it includes, {@value #LIBRARY},
 * are written beside the file edited, as {@link AppTextures} writes a
 * copy. A file there with the same text is used as it is; another file
 * of that name is never written over, the new one takes the next free
 * name, and the pass then includes it under that name.
 */
public final class MicrophoneNotes {
	public static final String PASS = "MicrophoneNotes.frag";
	public static final String LIBRARY = "lib/spectrum.glsl";
	/** The lines Samples adds. */
	public static final String SAMPLES =
			"#pragma se input microphone\nuniform highp sampler2D samples;";

	private MicrophoneNotes() {
	}

	/** Whether statement is what Notes asks for. */
	public static boolean asks(@NonNull String statement) {
		return statement.startsWith("#pragma se input \"" + PASS + "\"");
	}

	/**
	 * The two lines that read the pass, once the pass and the library
	 * are beside edited. The library is written first: where the pass
	 * cannot be written, no lines are returned and the library stays,
	 * which is harmless, and the next try uses it.
	 *
	 * @param pass    the text of the pass as it is bundled
	 * @param library the text of the library as it is bundled
	 */
	@NonNull
	public static Brought bring(@NonNull ProjectStore target,
			@NonNull ProjectPath edited, @NonNull String pass,
			@NonNull String library) {
		String folder = edited.getFolder();
		String at = folder.isEmpty() ? "" : folder + "/";
		AppTextures.Placed lib = AppTextures.place(target,
				at + "lib", "spectrum.glsl",
				library.getBytes(StandardCharsets.UTF_8));
		if (lib.path() == null) {
			return new Brought(null, LIBRARY, lib.problem());
		}
		String text = pass.replace("\"" + LIBRARY + "\"", "\"lib/" +
				lib.path().getFileName() + "\"");
		AppTextures.Placed placed = AppTextures.place(target, folder, PASS,
				text.getBytes(StandardCharsets.UTF_8));
		if (placed.path() == null) {
			return new Brought(null, PASS, placed.problem());
		}
		return new Brought("#pragma se input \"" +
				edited.relative(placed.path()) +
				"\"\nuniform sampler2D notes;", PASS, null);
	}
}
