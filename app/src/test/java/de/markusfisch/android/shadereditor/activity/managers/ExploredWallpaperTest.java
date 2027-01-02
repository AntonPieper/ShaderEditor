package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.pm.PackageManager;
import android.widget.ListView;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceFragmentCompat;

import com.google.android.material.snackbar.Snackbar;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.PreferencesActivity;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.preference.ShaderListPreference;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.service.TwoScreens;
import de.markusfisch.android.shadereditor.tuning.Adjusting;

// A shader of Explore that is the wallpaper is known as one, and no file of
// the library with the same path is.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-xhdpi",
		shadows = TwoScreens.class)
public class ExploredWallpaperTest extends DrawerOnScreen {
	private static final ProjectPath SILK =
			ProjectPath.of("Wallpapers/Silk/main.frag");

	private final Application app = RuntimeEnvironment.getApplication();
	private String examples;

	@Before
	public void wallpaperShown() {
		Shadows.shadowOf(app.getPackageManager()).setSystemFeature(
				PackageManager.FEATURE_LIVE_WALLPAPER, true);
		TwoScreens.show(TwoScreens.On.OURS, TwoScreens.On.SAME);
	}

	@Test
	public void anExampleThatIsTheWallpaperIsKnownAsSuch() {
		begin();
		openExample(SILK);
		assertEquals(app.getString(R.string.wallpaper), button());
		setWallpaper();

		assertEquals(app.getString(R.string.update_wallpaper), button());
		assertFalse(acts().contains(app.getString(
				R.string.use_on_lock_screen)));
		assertEquals(List.of(Row.Mark.WALLPAPER), marks());
	}

	@Test
	public void adjustingItSaysThatTheWallpaperHasNotChanged() {
		begin();
		openExample(SILK);
		setWallpaper();
		bar().dismiss();
		work();

		Screens.until("Adjust", () -> {
			work();
			ReflectionHelpers.callInstanceMethod(world(), "openAdjust");
			return ReflectionHelpers.<Adjusting>getField(world(), "adjusting")
					.isOpen();
		});
		Adjusting adjusting =
				ReflectionHelpers.getField(world(), "adjusting");
		Control control = adjusting.controls().get(0);
		adjusting.choose(control, other(control, adjusting.value(control)));
		world().onFrame();
		work();

		assertEquals(app.getString(R.string.wallpaper_unchanged), said());
	}

	@Test
	public void theSettingsCallItAsLastOpenedDoes() throws Exception {
		begin();
		openExample(SILK);
		setWallpaper();

		assertEquals("Silk", ReflectionHelpers.callStaticMethod(
				Class.forName("de.markusfisch.android.shadereditor." +
						"fragment.LibraryChoice"), "name",
				ClassParameter.from(Context.class, app),
				ClassParameter.from(Projects.class, new Projects(screen)),
				ClassParameter.from(String.class, Preferences.WALLPAPER_SHADER),
				ClassParameter.from(long.class, 0L)));
	}

	@Test
	public void theSettingsChooserOffersItAndSetsItAgain() throws Exception {
		begin();
		openExample(SILK);
		setWallpaper();
		Projects projects = new Projects(screen);
		String first = projects.wallpaper().current().folder().getName();
		// As a tap on its tile does.
		projects.noteOpened(examples, SILK, null);
		PreferencesActivity settings = screens.build(PreferencesActivity.class)
				.setup().get();
		Screens.settle(settings);
		PreferenceFragmentCompat fragment = (PreferenceFragmentCompat) settings
				.getSupportFragmentManager().findFragmentById(
						R.id.content_frame);
		ShaderListPreference row = fragment.findPreference(
				Preferences.WALLPAPER_SHADER);
		row.performClick();
		Screens.until("the chooser", () -> {
			Screens.settle(settings);
			return ShadowDialog.getLatestDialog() != null &&
					ShadowDialog.getLatestDialog().isShowing();
		});
		ListView list = ((AlertDialog) ShadowDialog.getLatestDialog())
				.getListView();
		List<String> names = new ArrayList<>();
		for (int i = 0; i < list.getCount(); ++i) {
			names.add(((DataRecords.ShaderInfo) list.getAdapter().getItem(i))
					.name());
		}
		int silk = names.indexOf("Silk");
		assertTrue(names.toString(), silk >= 0);
		assertEquals(silk, list.getCheckedItemPosition());
		Shadows.shadowOf(list).performItemClick(silk);
		Screens.until("the new copy", () -> {
			Screens.settle(settings);
			return !projects.wallpaper().current().folder().getName()
					.equals(first);
		});
	}

	@Test
	public void aFileOfTheLibraryWithItsPathIsNot() throws Exception {
		begin();
		file(SILK.toString(),
				"void main() {\n\tgl_FragColor = vec4(1.0);\n}\n", 1);
		openExample(SILK);
		setWallpaper();

		drawer.openFile(new Projects(screen).libraryKey(), SILK, null);
		awaitOpen(new Projects(screen).libraryKey(), SILK);
		assertEquals(app.getString(R.string.wallpaper), button());
	}

	// Another value than value that control takes.
	private static double[] other(Control control, double[] value) {
		double[] other = value.clone();
		other[0] = value[0] == control.min() ? control.max() : control.min();
		return other;
	}

	private Snackbar bar() {
		return (Snackbar) screen.getWindow().getDecorView()
				.getTag(R.id.message_kept);
	}

	private String said() {
		Snackbar bar = bar();
		return bar == null || !bar.isShownOrQueued() ? "" : ((TextView)
				ReflectionHelpers.<View>callInstanceMethod(bar, "getView")
						.findViewById(
						com.google.android.material.R.id.snackbar_text))
				.getText().toString();
	}

	private void begin() {
		start();
		Shadows.shadowOf(app).grantPermissions(
				android.Manifest.permission.INTERNET);
	}

	private void openExample(ProjectPath path) {
		openDrawer();
		drawer.showExamples();
		Screens.until("Explore", () -> {
			work();
			return browser.level().key() != null;
		});
		examples = ReflectionHelpers.getField(drawer, "examplesKey");
		drawer.openFile(examples, path, null);
		awaitOpen(examples, path);
	}

	// Until the file at path of the folder key is shown and runs.
	private void awaitOpen(String key, ProjectPath path) {
		Screens.until(path + " open", () -> {
			work();
			return ReflectionHelpers.<Object>getField(world(), "open")
					instanceof ProjectFile file &&
					file.getProject().id().equals(key) &&
					file.getPath().equals(path) &&
					path.equals(file.getProject().running());
		});
	}

	private LibraryScreen world() {
		return ReflectionHelpers.getField(screen, "screen");
	}

	private void setWallpaper() {
		world().updateWallpaper();
		Projects projects = new Projects(screen);
		Screens.until("the copy", () -> {
			work();
			return projects.wallpaper().current() != null;
		});
		work();
	}

	private String button() {
		work();
		return ((TextView) screen.findViewById(R.id.sheet_wallpaper))
				.getText().toString();
	}

	private List<String> acts() {
		List<String> titles = new ArrayList<>();
		// Only what is offered is read: no act is run.
		OpenShader.Actions none = (OpenShader.Actions) Proxy.newProxyInstance(
				OpenShader.Actions.class.getClassLoader(),
				new Class<?>[]{OpenShader.Actions.class},
				(proxy, method, args) -> method.getReturnType() ==
						boolean.class ? false : null);
		for (List<Act> group : world().subject(none).acts()) {
			for (Act act : group) {
				titles.add(act.title().toString());
			}
		}
		return titles;
	}

	// The marks of Silk's tile among the wallpapers of Explore.
	private List<Row.Mark> marks() {
		browser.go(Level.folder(examples, "Wallpapers"));
		Screens.until("the wallpapers", () -> {
			work();
			return names().contains("Silk");
		});
		for (Row row : rows()) {
			if (row.name().equals("Silk")) {
				return new ArrayList<>(row.marks());
			}
		}
		throw new AssertionError();
	}
}
