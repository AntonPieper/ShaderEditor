package de.markusfisch.android.shadereditor.activity;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.lifecycle.viewmodel.ViewModelInitializer;

import de.markusfisch.android.shadereditor.activity.managers.OpenState;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.project.Projects;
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
	private OpenState opened;
	@Nullable
	private LookSheet.Place looked;

	public ScreenModel(@NonNull ProjectHolds.Shared holds) {
		this.holds = holds;
	}

	@NonNull
	public ProjectHolds.Shared holds() {
		return holds;
	}

	/**
	 * What the screen before had open as it went, or null for the first:
	 * only that one reads what a process that ended has saved.
	 */
	@Nullable
	public OpenState opened() {
		return opened;
	}

	public void setOpened(@NonNull OpenState opened) {
		this.opened = opened;
	}

	/** The file the screen before had over the one open, once; or null. */
	@Nullable
	public LookSheet.Place takeLooked() {
		LookSheet.Place place = looked;
		looked = null;
		return place;
	}

	public void setLooked(@Nullable LookSheet.Place looked) {
		this.looked = looked;
	}

	@Override
	protected void onCleared() {
		holds.clear();
	}
}
