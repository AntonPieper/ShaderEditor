package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.tuning.Adjusting;

// Why what is kept beside a folder's files was not kept is said in the
// reader's language: what was chosen for the controls, how a shader of the
// library is run, and the move into it.
@RunWith(RobolectricTestRunner.class)
public class KeptRefusalTest extends DrawerOnScreen {
	@Test
	public void aFolderThatIsNotKnownIsSaidInGerman() {
		RuntimeEnvironment.setQualifiers("+de");
		start();
		Object library = ReflectionHelpers.getField(screen, "screen");
		Object adjusting = ReflectionHelpers.getField(library, "adjusting");
		Adjusting.Host host = ReflectionHelpers.getField(adjusting, "host");
		host.keep(new Adjusting.Shader("nobody", ProjectPath.of("a.frag")),
				List.of(), Map.of(), () -> {
				});
		View window = screen.getWindow().getDecorView();
		until("the refusal", () -> {
			work();
			return said(window).contains("der Ordner ist nicht bekannt");
		});
	}

	// A directory stands where the settings of the library are written.
	@Test
	public void aQualityThatIsNotKeptIsSaidInGerman() {
		RuntimeEnvironment.setQualifiers("+de");
		start();
		File settings = new File(screen.getFilesDir(), "library/settings");
		settings.delete();
		assertTrue(settings.mkdirs());
		LibraryLooks looks = ReflectionHelpers.getField(
				ReflectionHelpers.<Object>getField(screen, "screen"), "looks");
		looks.keepQuality(new Projects(screen).libraryKey(),
				ProjectPath.of("a.frag"), .5f);
		View window = screen.getWindow().getDecorView();
		until("the refusal", () -> {
			work();
			return said(window).contains("die Einstellungen der Bibliothek " +
					"lassen sich nicht schreiben");
		});
	}

	// What is said when the move from the database could not begin.
	@Test
	public void aMoveThatCannotBeginIsSaidInGerman() {
		RuntimeEnvironment.setQualifiers("+de");
		start();
		String told = LibraryStart.describe(screen,
				Said.of(Said.Kind.NOTE_NOT_READ), List.of());
		assertTrue(told, told.contains("der Vermerk über bereits Verschobenes"));
	}

	private static String said(View view) {
		StringBuilder all = new StringBuilder();
		if (view instanceof TextView text) {
			all.append(text.getText()).append('\n');
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				all.append(said(group.getChildAt(i))).append('\n');
			}
		}
		return all.toString();
	}
}
