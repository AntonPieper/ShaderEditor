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
 * A picture of a snapshot that keeps: it goes on from the state beside its
 * files. Only what runs as the wallpaper writes it back.
 */
public final class StartedSnapshot implements Keep.Holder {
	@NonNull
	private final Keep keep;
	// Read on the threads of Keep.
	@NonNull
	private volatile WallpaperSnapshots.Snapshot snapshot;

	private StartedSnapshot(@NonNull WallpaperSnapshots.Snapshot first,
			@Nullable WallpaperSnapshotLoader.Host host) {
		snapshot = first;
		keep = new Keep(KeptStorage.ofCopy(new KeptStorage.Shader() {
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

			@Override
			public boolean writes() {
				return host != null && host.keeps();
			}
		}));
	}

	/**
	 * Null where the shader, whose build is preparation, keeps nothing. host:
	 * says whether it is written back, or null for never.
	 */
	@Nullable
	public static StartedSnapshot of(
			@NonNull WallpaperSnapshots.Snapshot snapshot,
			@NonNull Preparation preparation,
			@Nullable WallpaperSnapshotLoader.Host host) {
		for (var pass : preparation.plan().passes()) {
			if (pass.keep() != null) {
				return new StartedSnapshot(snapshot, host);
			}
		}
		return null;
	}

	/**
	 * The picture goes on as turned, this snapshot with other values: that
	 * has the same state beside it, and the folder of this one goes with a
	 * later install.
	 */
	void goOn(@NonNull WallpaperSnapshots.Snapshot turned) {
		snapshot = turned;
	}

	@NonNull
	@Override
	public Keep keep() {
		return keep;
	}
}
