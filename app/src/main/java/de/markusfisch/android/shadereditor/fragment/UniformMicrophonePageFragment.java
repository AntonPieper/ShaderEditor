package de.markusfisch.android.shadereditor.fragment;

import android.app.Activity;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.SimpleAdapter;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.project.MicrophoneNotes;
import de.markusfisch.android.shadereditor.project.ProjectPath;

/**
 * Add input, Microphone: Notes, the pass that turns the samples into
 * notes with the library it needs, and Samples, the samples as they
 * are. Listed where the file edited is a shader of a folder, else why
 * not, as the page Shaders says it.
 */
public class UniformMicrophonePageFragment extends AddUniformPageFragment {
	private static final List<String> STATEMENTS = List.of(
			"#pragma se input \"" + MicrophoneNotes.PASS +
					"\"\nuniform sampler2D notes;",
			MicrophoneNotes.SAMPLES);

	private FolderInputs folder;

	@Override
	public View onCreateView(
			@NonNull LayoutInflater inflater,
			ViewGroup container,
			Bundle state) {
		View view = inflater.inflate(R.layout.fragment_uniform_preset_page,
				container, false);
		ListView list = view.findViewById(R.id.uniforms);
		TextView none = view.findViewById(R.id.no_uniforms);
		layoutOnAttach(list);
		list.setOnItemClickListener((parent, row, position, id) -> {
			Activity activity = requireActivity();
			AddUniformActivity.setAddUniformResult(activity,
					STATEMENTS.get(position));
			activity.finish();
		});
		folder = new FolderInputs(requireContext(),
				requireActivity().getIntent());
		folder.open(null, new FolderInputs.Listener() {
			@Override
			public void onFound(@NonNull List<ProjectPath> files) {
				list.setAdapter(new SimpleAdapter(requireContext(), List.of(
						Map.of("name", getString(R.string.microphone_notes),
								"rationale", getString(
										R.string.microphone_notes_rationale)),
						Map.of("name", getString(R.string.microphone_samples),
								"rationale", getString(
										R.string.microphone_samples_rationale))),
						R.layout.row_preset, new String[]{"name", "rationale"},
						new int[]{R.id.name, R.id.rationale}));
			}

			@Override
			public void onNone(@NonNull String why) {
				if (folder.inputs() == null) {
					none.setText(why);
					none.setVisibility(View.VISIBLE);
				}
			}
		});
		return view;
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		folder.close();
	}

	@Override
	protected void onSearch(@Nullable String query) {
	}
}
