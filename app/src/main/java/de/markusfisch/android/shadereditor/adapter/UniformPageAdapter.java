package de.markusfisch.android.shadereditor.adapter;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.Lifecycle;
import androidx.viewpager2.adapter.FragmentStateAdapter;

import com.google.android.material.tabs.TabLayout;
import com.google.android.material.tabs.TabLayoutMediator.TabConfigurationStrategy;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.fragment.UniformLibraryPageFragment;
import de.markusfisch.android.shadereditor.fragment.UniformMicrophonePageFragment;
import de.markusfisch.android.shadereditor.fragment.UniformPresetPageFragment;
import de.markusfisch.android.shadereditor.fragment.UniformSampler2dPageFragment;
import de.markusfisch.android.shadereditor.fragment.UniformSamplerCubePageFragment;
import de.markusfisch.android.shadereditor.fragment.UniformShaderPageFragment;
import de.markusfisch.android.shadereditor.project.HostDirective;

public class UniformPageAdapter extends FragmentStateAdapter implements TabConfigurationStrategy {
	// The page Libraries, after those that stand at their position.
	private static final int LIBRARIES = 7;
	// What the sampler to attach can hear, the last one.
	private static final int HEARD = 8;

	private final boolean shaders;
	private final boolean attaching;
	private final boolean cubes;
	private final boolean libraries;
	private final boolean hears;

	/**
	 * @param shaders   whether the file edited can read other shaders
	 * @param attaching whether to give an input to a sampler: only the
	 *                  pictures and shaders of the folder and, where it
	 *                  takes copies, the app's textures can be one
	 * @param cubes     whether that sampler is a samplerCube a copy of
	 *                  the app's cube maps can go to
	 * @param libraries whether the folder of the file can take a library
	 * @param hears     whether that sampler can have a sound
	 */
	public UniformPageAdapter(@NonNull FragmentManager fragmentManager,
			@NonNull Lifecycle lifecycle, boolean shaders,
			boolean attaching, boolean cubes, boolean libraries,
			boolean hears) {
		super(fragmentManager, lifecycle);
		this.shaders = shaders;
		this.attaching = attaching;
		this.cubes = cubes;
		this.libraries = libraries;
		this.hears = hears && attaching && !cubes;
	}

	// Libraries stand second.
	private int page(int position) {
		if (hears && position == 2) {
			return HEARD;
		} else if (attaching) {
			return cubes ? position + 1 : position * 2 + 1;
		} else if (!libraries || position == 0) {
			return position;
		}
		return position == 1 ? LIBRARIES : position - 1;
	}

	/** The position of the page Shaders. */
	public int shadersAt() {
		return attaching ? (cubes ? 2 : 1) : libraries ? 4 : 3;
	}

	@NonNull
	@Override
	public Fragment createFragment(int position) {
		return switch (page(position)) {
			default -> new UniformPresetPageFragment();
			case 1 -> new UniformSampler2dPageFragment();
			case 2 -> new UniformSamplerCubePageFragment();
			case 3 -> new UniformShaderPageFragment();
			case 4 -> UniformMicrophonePageFragment.of(
					HostDirective.MICROPHONE);
			case 5 -> UniformMicrophonePageFragment.of(HostDirective.PLAYBACK);
			case 6 -> UniformMicrophonePageFragment.of(HostDirective.SOUND);
			case LIBRARIES -> new UniformLibraryPageFragment();
			case HEARD -> UniformMicrophonePageFragment.ofChannel();
		};
	}

	@Override
	public int getItemCount() {
		return attaching ? cubes || hears ? 3 : 2
				: (shaders ? 7 : 3) + (libraries ? 1 : 0);
	}

	@Override
	public void onConfigureTab(@NonNull TabLayout.Tab tab, int position) {
		tab.setText(switch (page(position)) {
			default -> R.string.preset;
			case 1 -> R.string.sampler_2d;
			case 2 -> R.string.sampler_cube;
			case 3 -> R.string.shaders;
			case 4 -> R.string.passes_microphone;
			case 5 -> R.string.passes_playback;
			case 6, HEARD -> R.string.passes_sound;
			case LIBRARIES -> R.string.libraries;
		});
	}
}
