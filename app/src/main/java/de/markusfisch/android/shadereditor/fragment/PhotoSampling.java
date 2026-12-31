package de.markusfisch.android.shadereditor.fragment;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;

import java.util.Arrays;

import de.markusfisch.android.shadereditor.R;

/** How the photo of {@link PhotoSheet} is read, in words. */
public final class PhotoSampling extends BottomSheetDialogFragment {
	private static final String CHOSEN = "chosen";
	private static final String AROUND = "around";
	private static final int[] FIELDS = {R.id.sampling_min, R.id.sampling_mag,
			R.id.sampling_across, R.id.sampling_down};

	private String[] chosen;

	@NonNull
	static PhotoSampling of(@NonNull String[] sampling, boolean around) {
		Bundle arguments = new Bundle();
		arguments.putStringArray(CHOSEN, sampling);
		arguments.putBoolean(AROUND, around);
		PhotoSampling sheet = new PhotoSampling();
		sheet.setArguments(arguments);
		return sheet;
	}

	@Override
	public void onCreate(@Nullable Bundle state) {
		super.onCreate(state);
		chosen = (state != null ? state : requireArguments())
				.getStringArray(CHOSEN).clone();
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle state) {
		super.onSaveInstanceState(state);
		state.putStringArray(CHOSEN, chosen);
	}

	@Override
	public void onStart() {
		super.onStart();
		if (getDialog() instanceof BottomSheetDialog dialog) {
			dialog.getBehavior().setSkipCollapsed(true);
			dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
		}
	}

	@NonNull
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container, @Nullable Bundle state) {
		View view = inflater.inflate(R.layout.sheet_photo_sampling, container,
				false);
		for (int i = 0; i < FIELDS.length; ++i) {
			choice(view.findViewById(FIELDS[i]), i);
		}
		// A cubemap has no edges.
		int edges = requireArguments().getBoolean(AROUND) ? View.GONE
				: View.VISIBLE;
		view.findViewById(R.id.sampling_across_layout).setVisibility(edges);
		view.findViewById(R.id.sampling_down_layout).setVisibility(edges);
		view.findViewById(R.id.sampling_cancel).setOnClickListener(v ->
				dismiss());
		view.findViewById(R.id.sampling_done).setOnClickListener(v -> {
			((PhotoSheet) requireParentFragment()).setSampling(chosen);
			dismiss();
		});
		return view;
	}

	private void choice(MaterialAutoCompleteTextView field, int at) {
		String[] values = getResources().getStringArray(at == 0
				? R.array.photo_min_values : at == 1
				? R.array.photo_mag_values : R.array.photo_edge_values);
		String[] words = getResources().getStringArray(at == 0
				? R.array.photo_min_names : at == 1
				? R.array.photo_mag_names : R.array.photo_edge_names);
		field.setText(words[Arrays.asList(values).indexOf(chosen[at])], false);
		field.setSimpleItems(words);
		field.setOnItemClickListener((list, row, position, id) ->
				chosen[at] = values[position]);
	}
}
