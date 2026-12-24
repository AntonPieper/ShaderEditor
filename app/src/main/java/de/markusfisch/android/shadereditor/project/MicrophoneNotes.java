package de.markusfisch.android.shadereditor.project;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;

import de.markusfisch.android.shadereditor.project.AppTextures.Brought;

/**
 * Add to shader, Microphone or Sound, Notes: the pass that turns the samples
 * into notes, {@value #PASS} or {@value #SOUND_PASS}, and the library it
 * includes, {@value #LIBRARY}, are written beside the file edited, as
 * {@link AppTextures} writes a copy. A file there with the same text is
 * used as it is; another file of that name is never written over, the new
 * one takes the next free name, and the pass then includes it under that
 * name.
 */
public final class MicrophoneNotes {
	public static final String PASS = "MicrophoneNotes.frag";
	public static final String SOUND_PASS = "SoundNotes.frag";
	public static final String LIBRARY = "lib/spectrum.glsl";

	private MicrophoneNotes() {
	}

	/** The lines Samples adds for a word of #pragma se input. */
	@NonNull
	public static String samples(@NonNull String word) {
		return "#pragma se input " + word +
				"\nuniform highp sampler2D samples;";
	}

	/** What Notes asks for, for that word. */
	@NonNull
	public static String notes(@NonNull String word) {
		return "#pragma se input \"" + (HostDirective.SOUND.equals(word)
				? SOUND_PASS : PASS) + "\"\nuniform sampler2D notes;";
	}

	/** The pass statement asks for, or null when it is not of Notes. */
	@Nullable
	public static String asked(@NonNull String statement) {
		for (String pass : new String[]{PASS, SOUND_PASS}) {
			if (statement.startsWith("#pragma se input \"" + pass + "\"")) {
				return pass;
			}
		}
		return null;
	}

	/**
	 * The two lines that read the pass, once the pass and the library
	 * are beside edited. The library is written first: where the pass
	 * cannot be written, no lines are returned and the library stays,
	 * which is harmless, and the next try uses it.
	 *
	 * @param name    the name of the pass, one of the two
	 * @param pass    the text of the pass as it is bundled
	 * @param library the text of the library as it is bundled
	 */
	@NonNull
	public static Brought bring(@NonNull ProjectStore target,
			@NonNull ProjectPath edited, @NonNull String name,
			@NonNull String pass, @NonNull String library) {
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
		AppTextures.Placed placed = AppTextures.place(target, folder, name,
				text.getBytes(StandardCharsets.UTF_8));
		if (placed.path() == null) {
			return new Brought(null, name, placed.problem());
		}
		return new Brought("#pragma se input \"" +
				edited.relative(placed.path()) +
				"\"\nuniform sampler2D notes;", name, null);
	}
}
