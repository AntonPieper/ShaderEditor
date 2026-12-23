package de.markusfisch.android.shadereditor.git;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.project.Projects;

/** The store build has no Git, and no network to use it with. */
public final class GitFeature {
	private GitFeature() {
	}

	@Nullable
	public static GitDrawer of(@NonNull Activity activity,
			@NonNull Projects projects, @NonNull GitDrawer.Host host) {
		return null;
	}
}
