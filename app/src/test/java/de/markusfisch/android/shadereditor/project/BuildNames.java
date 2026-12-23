package de.markusfisch.android.shadereditor.project;

import java.util.List;

import de.markusfisch.android.shadereditor.editor.Text;

/** What BuildRecordTest reads of this package outside its public API. */
public final class BuildNames {
	private BuildNames() {
	}

	/** The files a text names, as the build reads them. */
	public static List<ProjectPath> named(ProjectPath file, String text) {
		return EditorLanguage.named(ShaderLanguage.GLSL, file,
				Text.of(text), new MemoryProjectFiles());
	}

	/** The generated text of DirectiveCases for this seed. */
	public static String generated(long seed) {
		return DirectiveCases.generate(seed);
	}
}
