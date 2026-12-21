package de.markusfisch.android.shadereditor.activity;

import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.lifecycle.viewmodel.ViewModelInitializer;

import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.navigation.Places;
import de.markusfisch.android.shadereditor.project.Projects;

/**
 * What of the main screen lives until the screen is left for good: a
 * screen made again after a configuration change finds it as it was.
 * The activity gets it once and hands it to the screen, which hands its
 * parts to the managers: the activity knows no world.
 */
public final class ScreenModel extends ViewModel {
	public static final ViewModelProvider.Factory FACTORY =
			ViewModelProvider.Factory.from(new ViewModelInitializer<>(
					ScreenModel.class, extras -> new ScreenModel(
							new ProjectHolds.Shared(new Projects(extras.get(
									ViewModelProvider.AndroidViewModelFactory
											.APPLICATION_KEY))))));

	@NonNull
	private final ProjectHolds.Shared holds;
	private final Places places = new Places();

	public ScreenModel(@NonNull ProjectHolds.Shared holds) {
		this.holds = holds;
	}

	@NonNull
	public ProjectHolds.Shared holds() {
		return holds;
	}

	@NonNull
	public Places places() {
		return places;
	}

	@Override
	protected void onCleared() {
		holds.clear();
	}
}
