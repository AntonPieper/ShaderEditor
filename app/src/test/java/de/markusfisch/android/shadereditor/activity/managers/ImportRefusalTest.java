package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static de.markusfisch.android.shadereditor.Screens.until;

import android.app.Application;
import android.os.Looper;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// What an import did not do is said in the reader's language.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "de")
public class ImportRefusalTest {
	private String failed;
	private LibraryAdd add;

	@Before
	public void setUp() {
		ReflectionHelpers.setStaticField(Projects.class, "libraryId", null);
		ReflectionHelpers.setStaticField(Projects.class, "live", null);
		ShaderEditorApp.preferences.init(RuntimeEnvironment.getApplication());
		FragmentActivity activity = Robolectric
				.buildActivity(FragmentActivity.class).get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		add = new LibraryAdd(activity,
				new Projects(RuntimeEnvironment.getApplication()),
				Database.getInstance(RuntimeEnvironment.getApplication())
						.getDataSource(), new LibraryAdd.Listener() {
					@Override
					public void onAdded(String key, ProjectPath path) {
					}

					@Override
					public void onCopied(String key, ProjectPath path,
							@NonNull OpenProject.Moment moment,
							@NonNull List<ProjectPath> copied) {
					}

					@Override
					public void onFailed(@NonNull String message) {
						failed = message;
					}
				});
	}

	@Test
	public void whyNothingWasImportedIsSaidInGerman() {
		String image = "{\"type\":\"image\",\"name\":\"Image\"," +
				"\"code\":\"void mainImage(out vec4 c, in vec2 p) {}\"}";
		add.importShaderToy("{\"renderpass\":[" + image + "," + image + "]}");
		until("what is told", () -> failed != null);
		assertEquals("Nicht aus ShaderToy importiert: der Shader hat " +
				"zwei Image-Passes", failed);
	}

	@Test
	public void whatWasNotCarriedOverIsSaidInGerman() {
		add.importShaderToy("{\"renderpass\":[{\"type\":\"image\"," +
				"\"name\":\"Image\",\"code\":\"void mainImage(out vec4 c, " +
				"in vec2 p) { c = texture(iChannel0, p); }\",\"inputs\":[" +
				"{\"channel\":0,\"ctype\":\"keyboard\"}]}]}");
		until("the dialog", () -> ShadowDialog.getLatestDialog() != null);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		String said = ((TextView) ((AlertDialog) ShadowDialog
				.getLatestDialog()).findViewById(android.R.id.message))
				.getText().toString();
		assertTrue(said, said.contains("main.frag: iChannel0 las die " +
				"Tastatur, die es in der App nicht gibt. Es liest Schwarz: " +
				"keine Taste ist gedr\u00fcckt."));
	}

	// An old shader with a character the old renderer read as nothing.
	@Test
	public void whyAnOldShaderWasNotAddedIsSaidInGerman() {
		add.add(null, "float a\u200bb;\nvoid main() {}\n", 1f, null);
		until("what is told", () -> failed != null);
		assertTrue(failed, failed.contains("Zeile 1 hat das Zeichen \u200b " +
				"mitten im Code"));
	}

	@Test
	public void whatToTakeOutOfAnOldShaderIsNamed() {
		add.add(null, "uniform sampler2D noise; ///min:l;mag:l; \u2603\n" +
				"void main() {}\n", 1f, null);
		until("what is told", () -> failed != null);
		assertEquals("Der Shader ließ sich nicht erstellen: Zeile 1 hat " +
				"das Zeichen \u2603 in einem Kommentar, den die Umwandlung " +
				"entfernt; entferne das Zeichen", failed);
	}
}
