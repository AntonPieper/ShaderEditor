package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;

import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.tuning.Adjusting;

// Why what is kept beside a folder's files was not kept is said in the
// reader's language: what was chosen for the controls.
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
