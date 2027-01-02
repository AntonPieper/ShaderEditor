package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertEquals;

import androidx.fragment.app.FragmentActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.fragment.UniformLibraryPageFragment;
import de.markusfisch.android.shadereditor.fragment.UniformMicrophonePageFragment;
import de.markusfisch.android.shadereditor.fragment.UniformPresetPageFragment;
import de.markusfisch.android.shadereditor.fragment.UniformSampler2dPageFragment;
import de.markusfisch.android.shadereditor.fragment.UniformSamplerCubePageFragment;
import de.markusfisch.android.shadereditor.fragment.UniformShaderPageFragment;

@RunWith(RobolectricTestRunner.class)
public class UniformPageAdapterTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void librariesStandSecondBesideTheSoundsPages() {
		FragmentActivity activity = screens.build(
				FragmentActivity.class).setup().get();
		UniformPageAdapter adapter = new UniformPageAdapter(
				activity.getSupportFragmentManager(), activity.getLifecycle(),
				true, false, false, true, false);
		List<Class<?>> pages = new ArrayList<>();
		for (int i = 0; i < adapter.getItemCount(); ++i) {
			pages.add(adapter.createFragment(i).getClass());
		}
		assertEquals(List.of(
				UniformPresetPageFragment.class,
				UniformLibraryPageFragment.class,
				UniformSampler2dPageFragment.class,
				UniformSamplerCubePageFragment.class,
				UniformShaderPageFragment.class,
				UniformMicrophonePageFragment.class,
				UniformMicrophonePageFragment.class,
				UniformMicrophonePageFragment.class), pages);
		assertEquals(UniformShaderPageFragment.class,
				adapter.createFragment(adapter.shadersAt()).getClass());
	}

	@Test
	public void onlyAChannelThatIsNoCubeHasThePageSound() {
		FragmentActivity activity = screens.build(
				FragmentActivity.class).setup().get();
		for (boolean[] is : new boolean[][]{
				{false, false}, {false, true}, {true, false}, {true, true}}) {
			UniformPageAdapter adapter = new UniformPageAdapter(
					activity.getSupportFragmentManager(),
					activity.getLifecycle(), true, true, is[0], false, is[1]);
			Class<?> last = adapter.createFragment(
					adapter.getItemCount() - 1).getClass();
			assertEquals(!is[0] && is[1] ? UniformMicrophonePageFragment.class
					: UniformShaderPageFragment.class, last);
		}
	}
}
