package de.markusfisch.android.shadereditor.service;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.opengl.KeptStorage;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;

/**
 * A picture of a snapshot that keeps: it starts from the state copied
 * beside its files and writes none back.
 */
public final class StartedSnapshot implements Keep.Holder {
	@NonNull
	private final Keep keep;

	private StartedSnapshot(@NonNull WallpaperSnapshots.Snapshot snapshot) {
		keep = new Keep(KeptStorage.readOnly(new KeptStorage.Shader() {
			@NonNull
			@Override
			public KeptStore store() {
				return snapshot.kept();
			}

			@NonNull
			@Override
			public ProjectPath path() {
				return snapshot.entry();
			}
		}));
	}

	/** Null where the shader, whose build is preparation, keeps nothing. */
	@Nullable
	public static StartedSnapshot of(
			@NonNull WallpaperSnapshots.Snapshot snapshot,
			@NonNull Preparation preparation) {
		for (var pass : preparation.plan().passes()) {
			if (pass.keep() != null) {
				return new StartedSnapshot(snapshot);
			}
		}
		return null;
	}

	@NonNull
	@Override
	public Keep keep() {
		return keep;
	}
}
