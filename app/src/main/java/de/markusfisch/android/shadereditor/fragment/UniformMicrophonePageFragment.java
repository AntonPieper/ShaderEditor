package de.markusfisch.android.shadereditor.fragment;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.SimpleAdapter;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.project.MicrophoneNotes;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * Add to shader, Microphone or Sound: Notes, the pass that turns the samples into
 * notes with the library it needs, and Samples, the samples as they
 * are. Listed where the file edited is a shader of a folder, else why
 * not, as the page Shaders says it.
 */
public class UniformMicrophonePageFragment extends AddUniformPageFragment {
	private static final String WORD = "word";

	private FolderInputs folder;

	// word is the source, one of HostDirective's.
	@NonNull
	public static Fragment of(@NonNull String word) {
		Bundle arguments = new Bundle();
		arguments.putString(WORD, word);
		Fragment page = new UniformMicrophonePageFragment();
		page.setArguments(arguments);
		return page;
	}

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
		// The passes of Notes are GLSL ES 3.00: said here, not by a build.
		String unable = unable(view.getContext());
		list.setOnItemClickListener((parent, row, position, id) -> {
			if (position == 0 && unable != null) {
				return;
			}
			Activity activity = requireActivity();
			String word = requireArguments().getString(WORD, "");
			AddUniformActivity.setAddUniformResult(activity, position == 0
					? MicrophoneNotes.notes(word)
					: MicrophoneNotes.samples(word));
			activity.finish();
		});
		folder = new FolderInputs(requireContext(),
				requireActivity().getIntent());
		folder.open(null, new FolderInputs.Listener() {
			@Override
			public void onFound(@NonNull List<ProjectPath> files) {
				list.setAdapter(new SimpleAdapter(requireContext(), List.of(
						Map.of("name", getString(R.string.microphone_notes),
								"rationale", unable != null ? unable
									: getString(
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

	// Why this device cannot run Notes, or null.
	@Nullable
	private static String unable(@NonNull Context context) {
		ActivityManager manager = context.getSystemService(
				ActivityManager.class);
		int gles = manager != null
				? manager.getDeviceConfigurationInfo().reqGlEsVersion
				: 0x30000;
		return gles >= 0x30000 ? null : SaidWords.of(context,
				Said.of(Said.Kind.NEEDS_GLES, 300, "3.0",
						(gles >> 16) + "." + (gles & 0xffff)));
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
