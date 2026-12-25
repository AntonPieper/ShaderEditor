package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertFalse;

import android.app.Dialog;
import android.content.DialogInterface;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;

// A name typed without its ending, in the drawer's Rename of a file.
@RunWith(RobolectricTestRunner.class)
public class RenameKeepsEndingTest {

	@Rule
	public final Screens screens = new Screens();

	private Object library;

	private String openPath() {
		return ReflectionHelpers.getField(library, "open")
				instanceof ProjectFile file
				? file.getPath().toString()
				: null;
	}

	@Test
	public void theShaderStaysAShader() {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		library = ReflectionHelpers.getField(activity, "screen");
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		boolean[] written = {false};
		projects.change(key, store -> {
			for (String name : new String[]{"s04984.frag", "other.frag",
					"demo.fs/main.frag"}) {
				store.write(ProjectPath.parse(name).value(),
						"void main() {}\n".getBytes(StandardCharsets.UTF_8),
						null);
			}
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the files", () -> written[0]);
		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		NavigationDrawer.Host host =
				ReflectionHelpers.getField(drawer, "host");
		host.onOpenFile(key, ProjectPath.of("s04984.frag"), false, null, null);
		until("the shader", () -> "s04984.frag".equals(openPath()));
		OpenProject project = ((ProjectFile) ReflectionHelpers.getField(
				library, "open")).getProject();
		FolderActions actions =
				ReflectionHelpers.getField(drawer, "folderActions");

		actions.rename(key, project, ProjectPath.of("s04984.frag"),
				new ArrayList<>(Arrays.asList("s04984.frag", "other.frag")),
				null);
		Dialog dialog = ShadowDialog.getLatestDialog();
		EditText name = dialog.findViewById(R.id.name);
		var rename = ((AlertDialog) dialog).getButton(
				DialogInterface.BUTTON_POSITIVE);
		// The name of another, typed without its ending, is taken.
		name.setText("Other");
		assertFalse(rename.isEnabled());
		name.setText("");
		assertFalse(rename.isEnabled());
		name.setText("s04984z");
		until("Rename", rename::isEnabled);
		rename.performClick();
		until("the new name", () -> "s04984z.frag".equals(openPath()));

		// A folder's name is as typed, also where it ends like a shader's.
		actions.rename(key, project, ProjectPath.of("demo.fs"),
				new ArrayList<>(), "demo.fs");
		dialog = ShadowDialog.getLatestDialog();
		((EditText) dialog.findViewById(R.id.name)).setText("other");
		var confirm = ((AlertDialog) dialog).getButton(
				DialogInterface.BUTTON_POSITIVE);
		until("Rename", confirm::isEnabled);
		confirm.performClick();
		boolean[] there = {false};
		until("the folder", () -> {
			projects.change(key, store -> {
				there[0] = store.exists(
						ProjectPath.of("other/main.frag"));
				return new ProjectStore.Done(null);
			}, done -> {
			});
			return there[0];
		});
	}
}
