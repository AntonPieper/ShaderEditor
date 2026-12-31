package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

/**
 * What the editor of the main screen has open. The activity and its
 * managers ask it for the toolbar's text and let it save, copy, delete,
 * share and install itself, without knowing where it is stored. Main
 * thread only.
 */
public interface OpenItem {
	enum Action {
		SAVE,
		SAVE_COPY,
		DELETE,
		SHARE,
		WALLPAPER,
		RUN_THIS_FILE
	}

	@NonNull
	String getTitle();

	// Null when it has none of its own and shows the frame rate.
	@Nullable
	String getSubtitle();

	/** The file that runs while another one is shown, or null. */
	@Nullable
	default String getRunsElsewhere() {
		return null;
	}

	// What of it is left where there is no room for all, longest first.
	@NonNull
	default List<String> getShorterSubtitles() {
		return List.of();
	}

	boolean isModified();

	void onTextModified();

	float getQuality();

	// It is saved with the text.
	void setQuality(float quality);

	// The methods below do nothing when it cannot.
	boolean can(@NonNull Action action);

	// Though it may not be possible now; what is not offered is not shown.
	default boolean offers(@NonNull Action action) {
		return true;
	}

	// When not explicit, only if it has unsaved changes.
	void save(boolean explicit);

	void saveCopy();

	// Whether delete asks by itself, as it has more to say.
	default boolean asksToDelete() {
		return false;
	}

	// And open what comes next.
	void delete();

	void share();

	boolean isWallpaper();

	void setAsWallpaper();

	default void runThisFile() {
	}

	// To type in, undo in, add a uniform to, run.
	default boolean hasText() {
		return true;
	}
}
