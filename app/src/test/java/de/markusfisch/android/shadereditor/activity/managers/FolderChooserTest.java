package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.lang.reflect.Proxy;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.Projects;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class FolderChooserTest {
	@Rule
	public final Screens screens = new Screens();

	static FolderChooser open(AppCompatActivity activity) {
		ShaderEditorApp.preferences.init(activity);
		Handler handler = new Handler(Looper.getMainLooper());
		StorageRoot storage = new StorageRoot(activity);
		return new FolderChooser(activity, new ProjectHolds(
				new ProjectHolds.Shared(new Projects(activity), 0)),
				Runnable::run, handler, storage, new LibraryRoot(activity,
				storage, Runnable::run, handler, () -> {
		}), Level.TOP, null, null, null, (FolderChooser.Host)
				Proxy.newProxyInstance(FolderChooser.class.getClassLoader(),
						new Class<?>[]{FolderChooser.Host.class},
						(proxy, method, args) -> null));
	}

	@Test
	public void theTitleSaysThatALibraryIsAdded() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		FolderChooser chooser = open(controller.setup().get());
		TextView title = ShadowDialog.getLatestDialog().findViewById(
				R.id.chooser_title);
		assertEquals(View.GONE, title.getVisibility());
		chooser.library(null);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertTrue(title.isShown());
		assertEquals("Add a library of mine", title.getText().toString());
	}

	// Three lines of title left the list one row on a small screen.
	@Test
	@Config(sdk = 23, qualifiers = "w360dp-h640dp-xxhdpi", fontScale = 2f)
	public void theTitleLeavesTheListItsRoomWithLargeText() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		FolderChooser chooser = open(controller.setup().get());
		chooser.library(null);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		TextView title = ShadowDialog.getLatestDialog().findViewById(
				R.id.chooser_title);
		assertEquals(22 * 1.3f * 3, title.getTextSize(), 1f);
	}
}
