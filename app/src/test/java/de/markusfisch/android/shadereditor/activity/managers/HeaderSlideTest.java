package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.SheetPage;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w360dp-h640dp", sdk = 23)
public class HeaderSlideTest {
	@Rule
	public final Screens screens = new Screens();

	private View drawer;
	private FolderBrowser browser;

	// A level with a line under the path is higher at its header. The
	// level left must not jump down by it: the height goes with the slide.
	@Test
	public void theHeaderGrowsWithTheSlide() {
		open();
		View below = drawer.findViewById(R.id.navigation_lists);
		int before = below.getTop();

		// Frames that take their time, so that there is one in between.
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
		// Where the lists stand in every frame that is drawn.
		List<Integer> drawn = new ArrayList<>();
		browser.go(Level.root("sky"));
		// Added after the browser's own, which holds a frame back by
		// asking for another layout.
		drawer.getViewTreeObserver().addOnPreDrawListener(() -> {
			if (!below.isLayoutRequested() && !drawer.isLayoutRequested()) {
				drawn.add(below.getTop() +
						Math.round(below.getTranslationY()));
			}
			return true;
		});
		// Well past the slide, a frame at a time.
		for (int i = 0; i < 30; ++i) {
			shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
		}

		int after = drawn.get(drawn.size() - 1);
		assertTrue("no higher: " + drawn, after > before);
		assertTrue(before + " then " + drawn,
				drawn.get(0) < before + (after - before) / 2);
	}

	// A level beside replaces without a slide, also amid one: nothing of
	// that slide stays, which drew the lists over the path.
	@Test
	public void aLevelBesideAmidTheSlideEndsIt() {
		open();
		View below = drawer.findViewById(R.id.navigation_lists);
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
		browser.go(Level.root("sky"));
		for (int i = 0; i < 4; ++i) {
			shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
		}
		assertNotNull("not amid it", drawer.findViewById(
				R.id.navigation_header).getClipBounds());

		browser.go(Level.root("other"));

		assertEquals(0, below.getTranslationY(), 0);
		assertNull(drawer.findViewById(R.id.navigation_header)
				.getClipBounds());
	}

	// The page, in the list at its top.
	private void open() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		drawer = LayoutInflater.from(activity)
				.inflate(R.layout.shader_sheet, null);
		activity.setContentView(drawer);
		((SheetPage) drawer).setListener(new SheetPage.Listener() {
			@Override
			public void onScrolled() {
			}

			@Override
			public void onStands() {
			}

			@Override
			public void onScrolling(boolean scrolling) {
			}

			@Override
			public void onLetGo() {
			}

			@Override
			public void onBegins(int left) {
			}
		});
		((SheetPage) drawer).setRaised(true, Integer.MAX_VALUE);
		Projects projects = new Projects(activity);
		StorageRoot storage = new StorageRoot(activity);
		Handler handler = new Handler(Looper.getMainLooper());
		browser = new FolderBrowser(drawer,
				new ProjectHolds(new ProjectHolds.Shared(projects, 0)),
				Runnable::run, handler, storage, new LibraryRoot(activity,
				storage, Runnable::run, handler, () -> {
		}), null, null, new FolderBrowser.Host() {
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
		});
		browser.setGit(new GitDrawer() {
			@Override
			public void addClone(@NonNull Menu menu) {
			}

			@Override
			public void addActions(@NonNull Menu menu, String path,
					@NonNull Level level) {
			}

			@NonNull
			@Override
			public Listing decorate(@NonNull Level level,
					@NonNull Listing listing, @NonNull View line,
					@NonNull TextView action) {
				return level.equals(Level.TOP) ? listing : new Listing(
						listing.title(), "github.com/a/sky",
						listing.readOnly(), listing.sortable(),
						listing.bar(), listing.intro(), listing.sections(),
						listing.notice());
			}

			@Override
			public void setShown(ProjectPath path, boolean drawn) {
			}

			@Override
			public void destroy() {
			}
		});
		browser.go(Level.TOP);
		((SheetPage) drawer).toList(false);
		shadowOf(Looper.getMainLooper()).idle();
	}
}
