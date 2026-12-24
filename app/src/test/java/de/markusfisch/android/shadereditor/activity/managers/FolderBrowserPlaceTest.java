package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.project.Projects;

// The place of a level whose folder is still read, as from a slow one.
@RunWith(RobolectricTestRunner.class)
public class FolderBrowserPlaceTest {
	private static final class Host implements FolderBrowser.Host {
		@Override
		public void onListed(@NonNull NavigationAdapter adapter,
				@NonNull Level level, @NonNull Listing listing) {
		}

		@Override
		public void onTop() {
		}

		@Override
		public void onTap(@NonNull Item item) {
		}

		@Override
		public void onLongPress(@NonNull Item item, @NonNull View view) {
		}

		@Override
		public void onNotice(@NonNull Notice.Action action) {
		}
	}

	@Rule
	public final Screens screens = new Screens();

	private FolderBrowser browser() {
		var screen = screens.build(AppCompatActivity.class);
		AppCompatActivity activity = screen.get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		screen.setup();
		StorageRoot storage = new StorageRoot(activity);
		Handler handler = new Handler(Looper.getMainLooper());
		return new FolderBrowser(LayoutInflater.from(activity)
				.inflate(R.layout.navigation_drawer, null, false),
				new ProjectHolds(new ProjectHolds.Shared(
						new Projects(activity), 0)),
				never -> {
				}, handler, storage, new LibraryRoot(activity, storage,
				never -> {
				}, handler, () -> {
		}), null, null, new Host());
	}

	@Test
	public void itIsNotTheOneOfALevelGoneToMeanwhile() {
		FolderBrowser browser = browser();
		browser.go(Level.folder("folder", "many"));
		Bundle state = new Bundle();
		browser.save(state);
		browser.restore(state);
		assertTrue(browser.isRestoring());
		browser.go(Level.folder("folder", "many"));
		assertTrue(browser.isRestoring());
		browser.go(Level.folder("folder", "other"));
		assertFalse(browser.isRestoring());
		browser.destroy();
	}

	// Android can hand back what the app saved before an update.
	@Test
	public void aSearchSavedBeforeLinesOpenedComesBack() {
		FolderBrowser browser = browser();
		Bundle state = new Bundle();
		browser.save(state);
		state.putString("query", "noise");
		state.putInt("shown", 200);
		browser.restore(state);
		Bundle again = new Bundle();
		browser.save(again);
		assertEquals("noise", again.getString("query"));
		browser.destroy();
	}
}
