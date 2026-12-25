package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;

import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.NewSheet;

// What a project and the store of projects refuse is said in the reader's
// language where it is shown.
@RunWith(RobolectricTestRunner.class)
public class ProjectRefusalTest extends DrawerOnScreen {
	// OpenProject reads the manifest, the list of shaders says why not.
	@Test
	public void aManifestThatIsNoTextIsSaidInGerman() throws IOException {
		RuntimeEnvironment.setQualifiers("+de");
		start();
		file("Broken/main.frag", "void main() { }\n", 1);
		File manifest = new File(library, "Broken/shader-project.json");
		Files.write(manifest.toPath(), new byte[]{(byte) 0xff, 0});
		enter("Broken");
		View window = screen.getWindow().getDecorView();
		until("the refusal", () -> {
			work();
			return said(window).contains("Ungültig: das ist kein Text");
		});
	}

	// Projects does not know the project, the sheet for a new file says it.
	@Test
	public void aProjectThatIsNotKnownIsSaidInGerman() {
		RuntimeEnvironment.setQualifiers("+de");
		start();
		NewFile made = new NewFile(screen, new ProjectHolds(
				new ProjectHolds.Shared(new Projects(screen), 0)),
				Runnable::run, new Handler(Looper.getMainLooper()),
				silent(NewFile.Created.class));
		made.show(new NewSheet(screen, NewSheet.Kind.FOLDER,
						silent(NewSheet.Listener.class)),
				Level.folder("nobody", ""));
		View sheet = ShadowDialog.getLatestDialog().getWindow()
				.getDecorView();
		until("the refusal", () -> {
			work();
			return said(sheet).contains("dieses Projekt ist nicht bekannt");
		});
	}

	private <T> T silent(Class<T> type) {
		return type.cast(Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[]{type}, (proxy, method, args) -> null));
	}

	private static String said(View view) {
		StringBuilder all = new StringBuilder();
		if (view instanceof TextView text) {
			all.append(text.getText()).append('\n').append(text.getError());
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				all.append(said(group.getChildAt(i))).append('\n');
			}
		}
		return all.toString();
	}
}
