package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;

import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LifecycleRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.R;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class UniformPagesFragmentTest {
	// What watches the fragment for a view keeps that view, as long as the
	// fragment lives behind the parameters of a sampler.
	@Test
	public void aViewThatIsGoneLeavesNothingWatchingTheFragment() {
		ActivityController<AppCompatActivity> controller =
				Robolectric.buildActivity(AppCompatActivity.class);
		AppCompatActivity activity = controller.get();
		activity.setTheme(R.style.Theme_ShaderEditor);
		controller.setup();
		UniformPagesFragment pages = new UniformPagesFragment();
		var fragments = activity.getSupportFragmentManager();
		fragments.beginTransaction().add(android.R.id.content, pages)
				.commitNow();
		idle();
		int shown = watching(pages);

		for (int i = 0; i < 3; ++i) {
			fragments.beginTransaction()
					.replace(android.R.id.content, new Fragment())
					.addToBackStack(null).commit();
			idle();
			fragments.popBackStack();
			idle();
		}

		assertEquals(shown, watching(pages));
	}

	private static int watching(Fragment fragment) {
		return ((LifecycleRegistry) fragment.getLifecycle()).getObserverCount();
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
