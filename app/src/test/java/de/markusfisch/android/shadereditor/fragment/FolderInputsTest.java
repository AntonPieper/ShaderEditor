package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertFalse;

import android.content.Intent;

import androidx.annotation.NonNull;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;

import java.util.List;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.managers.ProjectFile;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;

@RunWith(RobolectricTestRunner.class)
public class FolderInputsTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void theFolderStaysOpenAsLongAsThePage() {
		ActivityController<MainActivity> below =
				screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(below);
		ProjectFile file = ReflectionHelpers.getField(ReflectionHelpers
				.getField(below.get(), "screen"), "open");
		OpenProject project = file.getProject();
		FolderInputs page = new FolderInputs(below.get()
				.getApplicationContext(), new Intent()
				.putExtra(AddUniformActivity.PROJECT, project.id())
				.putExtra(AddUniformActivity.FILE, file.getPath()
						.toString()));
		page.open(null, new FolderInputs.Listener() {
			@Override
			public void onFound(@NonNull List<ProjectPath> files) {
			}

			@Override
			public void onNone(@NonNull String why) {
				throw new AssertionError(why);
			}
		});
		Screens.until("the page knows its folder",
				() -> page.project() == project);
		Screens.settle(below.get());
		below.pause().stop().destroy();
		assertFalse(project.closed());
		page.close();
		Screens.until("it is closed", project::closed);
	}
}
