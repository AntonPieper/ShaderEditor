package de.markusfisch.android.shadereditor.fragment;

import android.app.Activity;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.tabs.TabLayout;
import com.google.android.material.tabs.TabLayoutMediator;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.adapter.UniformPageAdapter;

public class UniformPagesFragment extends Fragment {
	@Override
	public View onCreateView(
			@NonNull LayoutInflater inflater,
			ViewGroup container,
			Bundle state) {
		Activity activity = getActivity();
		if (activity != null) {
			// Reset title if we're coming back from another fragment,
			// to what the button that opened the screen says.
			activity.setTitle(activity.getIntent().hasExtra(
					AddUniformActivity.INPUT_FOR)
					? R.string.passes_add_input
					: R.string.add_uniform);
		}

		View view = inflater.inflate(
				R.layout.fragment_uniform_pages,
				container,
				false);

		ViewPager2 viewPager = view.findViewById(R.id.pager);
		boolean shaders = requireActivity().getIntent().hasExtra(
				AddUniformActivity.PROJECT);
		var intent = requireActivity().getIntent();
		var adapter = new UniformPageAdapter(getChildFragmentManager(),
				getLifecycle(), shaders,
				intent.hasExtra(AddUniformActivity.INPUT_FOR),
				AbstractSamplerPropertiesFragment.SAMPLER_CUBE.equals(
						intent.getStringExtra(AddUniformActivity.INPUT_TYPE)),
				intent.getBooleanExtra(AddUniformActivity.COPIES, false) &&
						!intent.hasExtra(AddUniformActivity.INPUT_FOR));
		viewPager.setAdapter(adapter);
		if (intent.getBooleanExtra(AddUniformActivity.SHADERS, false) &&
				state == null) {
			viewPager.setCurrentItem(adapter.shadersAt(), false);
		} else if (intent.getBooleanExtra(AddUniformActivity.LIBRARIES,
				false) && state == null) {
			// The second page, where there are copies to make.
			viewPager.setCurrentItem(1, false);
		}
		TabLayout tabs = view.findViewById(R.id.tab_layout);
		if (shaders) {
			// Four words do not fit side by side in every language and
			// font size: then they scroll, instead of one wrapping.
			tabs.setTabMode(TabLayout.MODE_AUTO);
		}
		new TabLayoutMediator(tabs, viewPager, adapter).attach();

		return view;
	}
}
