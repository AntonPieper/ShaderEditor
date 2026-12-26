package de.markusfisch.android.shadereditor.fragment;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.ValueAsk;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/** Where the editor asks the running shader for the value of a name. */
public interface ValueSource {
	/** The file in the editor, or null where no value can be asked. */
	@Nullable
	ProjectPath file();

	/** As ShaderEngine.askValue(). */
	void ask(@Nullable ValueAsk ask,
			@Nullable ShaderEngine.ValueListener listener);
}
