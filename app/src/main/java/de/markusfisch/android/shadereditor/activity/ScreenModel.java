package de.markusfisch.android.shadereditor.activity;

import android.app.Application;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.lifecycle.viewmodel.ViewModelInitializer;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import de.markusfisch.android.shadereditor.activity.managers.Writing;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.tuning.Adjusting;
import de.markusfisch.android.shadereditor.widget.LookSheet;

/**
 * What of the main screen lives until the screen is left for good: a
 * screen made again after a configuration change finds it as it was.
 * The activity gets it once and hands it to the screen, which hands its
 * parts to the managers: the activity knows no world.
 */
public final class ScreenModel extends ViewModel {
	public static final ViewModelProvider.Factory FACTORY =
			ViewModelProvider.Factory.from(new ViewModelInitializer<>(
					ScreenModel.class, extras -> {
				Application app = extras.get(ViewModelProvider
						.AndroidViewModelFactory.APPLICATION_KEY);
				return new ScreenModel(new ProjectHolds.Shared(
						new Projects(app), Projects.usualMemory(app) / 8));
			}));

	@NonNull
	private final ProjectHolds.Shared holds;
	@Nullable
	private Bundle left;
	@Nullable
	private String untold;
	@Nullable
	private LookSheet.Shown looked;
	@Nullable
	private Writing writing;
	private final MutableLiveData<Intent> unplaced = new MutableLiveData<>();
	private final ConcurrentMap<Adjusting.Shader, Object> tuned =
			new ConcurrentHashMap<>();

	public ScreenModel(@NonNull ProjectHolds.Shared holds) {
		this.holds = holds;
	}

	@NonNull
	public ProjectHolds.Shared holds() {
		return holds;
	}

	/**
	 * The state of the screen before as it went, or null for the first:
	 * only that one reads what Android saved, which is older when a file
	 * came while the screen was stopped.
	 */
	@Nullable
	public Bundle left() {
		return left;
	}

	public void setLeft(@NonNull Bundle left) {
		this.left = left;
	}

	/** What went wrong while no screen was in front, once; or null. */
	@Nullable
	public String takeUntold() {
		String message = untold;
		untold = null;
		return message;
	}

	public void setUntold(@NonNull String message) {
		untold = message;
	}

	/** The file the screen before had over the one open, once; or null. */
	@Nullable
	public LookSheet.Shown takeLooked() {
		LookSheet.Shown shown = looked;
		looked = null;
		return shown;
	}

	public void setLooked(@Nullable LookSheet.Shown looked) {
		this.looked = looked;
	}

	/** The description or README being written, or null. */
	@Nullable
	public Writing writing() {
		return writing;
	}

	public void setWriting(@Nullable Writing writing) {
		this.writing = writing;
	}

	/**
	 * The answer of Add uniform/texture whose screen went while its copy
	 * was being made, for the screen that follows.
	 */
	@NonNull
	public MutableLiveData<Intent> unplaced() {
		return unplaced;
	}

	/** The pictures still owed to a tuned control. */
	@NonNull
	public ConcurrentMap<Adjusting.Shader, Object> tuned() {
		return tuned;
	}

	@Override
	protected void onCleared() {
		holds.clear();
	}
}
