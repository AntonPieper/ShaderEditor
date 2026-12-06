package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Nothing is open: where the shaders are files, before the library is
 * known, between two files, and in a library without one. Nothing is
 * typed, saved, copied, deleted, shared, run or offered. A state of its
 * own, so that no database shader has to stand in for it.
 */
public final class NothingOpen implements OpenItem {
	@NonNull
	private final String title;
	@NonNull
	private final OpenState state;

	// title: what the toolbar says; kind: NOTHING, STARTING or MOVING.
	public NothingOpen(@NonNull String title, @NonNull OpenState.Kind kind) {
		this.title = title;
		state = switch (kind) {
			case NOTHING -> OpenState.NOTHING;
			case STARTING -> OpenState.STARTING;
			case MOVING -> OpenState.MOVING;
			default -> throw new IllegalArgumentException(
					kind + " has something open");
		};
	}

	// Kept when the screen is made again.
	@NonNull
	public OpenState state() {
		return state;
	}

	public boolean waits() {
		return state.showsLibrary();
	}

	@NonNull
	@Override
	public String getTitle() {
		return title;
	}

	@Nullable
	@Override
	public String getSubtitle() {
		return null;
	}

	@Override
	public boolean isModified() {
		return false;
	}

	@Override
	public void onTextModified() {
	}

	@Override
	public float getQuality() {
		return 1f;
	}

	@Override
	public void setQuality(float quality) {
	}

	@Override
	public boolean can(@NonNull Action action) {
		return false;
	}

	@Override
	public boolean offers(@NonNull Action action) {
		return false;
	}

	@Override
	public boolean hasText() {
		return false;
	}

	@Override
	public void save(boolean explicit) {
	}

	@Override
	public void saveCopy() {
	}

	@Override
	public void delete() {
	}

	@Override
	public void share() {
	}

	@Override
	public boolean isWallpaper() {
		return false;
	}

	@Override
	public void setAsWallpaper() {
	}
}
