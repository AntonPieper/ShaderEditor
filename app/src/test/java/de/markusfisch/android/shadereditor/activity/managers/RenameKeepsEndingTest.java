package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.content.DialogInterface;
import android.view.View;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.textfield.TextInputLayout;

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

	private static View line(TextInputLayout field) {
		return field.findViewById(
				com.google.android.material.R.id.textinput_helper_text);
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
					"demo.fs/main.frag",
					"dots.frag", "dots.vert"}) {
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
		TextInputLayout field = dialog.findViewById(R.id.name_layout);
		name.setText("x.png");
		assertEquals(activity.getString(R.string.nav_name_not_listed),
				String.valueOf(field.getHelperText()));
		assertTrue(rename.isEnabled());
		// An error wins over the line.
		name.setText("other.frag");
		assertNull(field.getHelperText());
		name.setText("x*.png");
		assertNull(field.getHelperText());
		name.setText("s04984y");
		assertEquals(activity.getString(R.string.nav_name_becomes,
				"s04984y.frag"), String.valueOf(field.getHelperText()));
		// Read when it appears, not again at every letter. A screen reader
		// hears nothing from a view it takes for unimportant.
		assertTrue(line(field).isImportantForAccessibility());
		assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, line(field)
				.getAccessibilityLiveRegion());
		name.setText("s04984z");
		assertEquals(View.ACCESSIBILITY_LIVE_REGION_NONE, line(field)
				.getAccessibilityLiveRegion());
		name.setText("s04984z.frag");
		assertNull(field.getHelperText());
		name.setText("s04984z");
		until("Rename", rename::isEnabled);
		rename.performClick();
		until("the new name", () -> "s04984z.frag".equals(openPath()));

		// A typed ending is taken, whichever it is.
		actions.rename(key, project, ProjectPath.of("s04984z.frag"),
				new ArrayList<>(Arrays.asList("s04984z.frag", "other.frag")),
				null);
		dialog = ShadowDialog.getLatestDialog();
		((EditText) dialog.findViewById(R.id.name)).setText("x.png");
		var taken = ((AlertDialog) dialog).getButton(
				DialogInterface.BUTTON_POSITIVE);
		until("Rename", taken::isEnabled);
		taken.performClick();
		until("the typed name", () -> "x.png".equals(openPath()));

		// The vertex shader beside it cannot follow to such a name.
		actions.rename(key, project, ProjectPath.of("dots.frag"),
				new ArrayList<>(Arrays.asList("dots.frag", "dots.vert")),
				null);
		dialog = ShadowDialog.getLatestDialog();
		((EditText) dialog.findViewById(R.id.name)).setText("y.png");
		assertEquals(activity.getString(R.string.nav_name_vertex_left,
				"dots.vert"), String.valueOf(((TextInputLayout) dialog
				.findViewById(R.id.name_layout)).getHelperText()));
		dialog.dismiss();

		// A vertex shader that comes to stand beside an older shader would
		// make it an error: said before, as New says it.
		actions.rename(key, project, ProjectPath.of("dots.vert"),
				new ArrayList<>(Arrays.asList("dots.vert", "other.frag")),
				null);
		dialog = ShadowDialog.getLatestDialog();
		((EditText) dialog.findViewById(R.id.name)).setText("other.vert");
		TextInputLayout vertex = dialog.findViewById(R.id.name_layout);
		String needs = activity.getString(R.string.nav_new_vertex_needs,
				"other.frag");
		until("what it needs", () -> vertex.getHelperText() != null &&
				needs.contentEquals(vertex.getHelperText()));
		// The ending that is added stays said above it.
		((EditText) dialog.findViewById(R.id.name)).setText("other");
		String both = activity.getString(R.string.nav_name_becomes,
				"other.vert") + "\n" + needs;
		until("both", () -> vertex.getHelperText() != null &&
				both.contentEquals(vertex.getHelperText()));
		((EditText) dialog.findViewById(R.id.name)).setText("alone.vert");
		assertNull(vertex.getHelperText());
		dialog.dismiss();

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
