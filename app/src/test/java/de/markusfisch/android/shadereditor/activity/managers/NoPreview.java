package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;

import de.markusfisch.android.shadereditor.opengl.ShaderEngine;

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
