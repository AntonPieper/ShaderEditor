package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;

import de.markusfisch.android.shadereditor.opengl.PassValues;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.Said;

// A screen on which nothing is drawn.
final class NoPreview implements LibraryShare.Preview {
	@Override
	public String key() {
		return null;
	}

	@Override
	public ProjectHolds.Picture picture() {
		return null;
	}

	@Override
	public void take(@NonNull Object picture,
			@NonNull Consumer<ShaderEngine.Screenshot> taken) {
		taken.accept(null);
	}

	@Override
	public void read(PassValues.Pass pass,
			@NonNull Consumer<PassValues> read) {
		read.accept(PassValues.notRead(Said.Kind.VALUES_NOT_READ));
	}

	@NonNull
	@Override
	public Supplier<Boolean> canFilm() {
		return () -> false;
	}

	@Override
	public String filmSays() {
		return null;
	}

	@Override
	public void film(@NonNull String name) {
	}
}
