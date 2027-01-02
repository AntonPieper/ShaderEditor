package de.markusfisch.android.shadereditor.fragment;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.editor.NewSound;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * Add to shader, Microphone, Playback or Sound: on Sound first New sound,
 * or Open the sound, and Song, or Another song alone, for the shader that
 * runs; Notes, a pass of the bundled library
 * spectrum, which is added with it, and Samples, the samples as they are.
 * Listed where the file edited is a shader of a folder, else why not, as the
 * page Shaders says it. For a channel of a ShaderToy tab it is one page with
 * a row for each source, the microphone and what the phone plays.
 */
public class UniformMicrophonePageFragment extends AddUniformPageFragment {
	private static final String WORD = "word";
	// The keys of a row, and which row it is.
	private static final String ROW = "row";
	private static final String DEAD = "dead";
	private static final String SOUND_ROW = "sound";
	private static final String SONG_ROW = "song";
	private static final String NOTES_ROW = "notes";
	private static final String SAMPLES_ROW = "samples";

	private FolderInputs folder;
	// The shader that runs, once a row is for it.
	private ProjectPath running;

	// word is the source, one of HostDirective's.
	@NonNull
	public static Fragment of(@NonNull String word) {
		Bundle arguments = new Bundle();
		arguments.putString(WORD, word);
		Fragment page = new UniformMicrophonePageFragment();
		page.setArguments(arguments);
		return page;
	}

	/** The page of the sampler that gets an input, with both sources. */
	@NonNull
	public static Fragment ofChannel() {
		return of("");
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
		String word = requireArguments().getString(WORD, "");
		List<Map<String, String>> rows = new ArrayList<>();
		SimpleAdapter adapter = new SimpleAdapter(requireContext(), rows,
				R.layout.row_preset, new String[]{"name", "rationale"},
				new int[]{R.id.name, R.id.rationale});
		list.setAdapter(adapter);
		list.setOnItemClickListener((parent, row, position, id) -> {
			String picked = rows.get(position).get(ROW);
			if (rows.get(position).get(DEAD) != null) {
				return;
			}
			AddUniformActivity activity =
					(AddUniformActivity) requireActivity();
			if (SONG_ROW.equals(picked)) {
				activity.startPickSong(running);
				return;
			} else if (SOUND_ROW.equals(picked)) {
				activity.answer(new Intent().putExtra(
						AddUniformActivity.SOUND, true));
			} else if (word.isEmpty()) {
				activity.answer(new Intent().putExtra(
						AddUniformActivity.LIBRARY, LibraryAdding.pass(
								"spectrum", transform(picked))));
			} else if (NOTES_ROW.equals(picked)) {
				activity.answer(new Intent().putExtra(
						AddUniformActivity.LIBRARY, notes(word)));
			} else {
				AddUniformActivity.setAddUniformResult(activity,
						samples(word));
			}
			activity.finish();
		});
		folder = new FolderInputs(requireContext(),
				requireActivity().getIntent());
		folder.open(null, new FolderInputs.Listener() {
			@Override
			public void onFound(@NonNull List<ProjectPath> files) {
				if (word.isEmpty()) {
					rows.add(row(HostDirective.MICROPHONE,
							getString(R.string.passes_microphone),
							unable != null ? unable : getString(
									R.string.microphone_channel_rationale),
							unable != null));
					rows.add(row(HostDirective.PLAYBACK,
							getString(R.string.passes_playback),
							unable != null ? unable : getString(
									R.string.playback_channel_rationale),
							unable != null));
					none.setVisibility(View.GONE);
					adapter.notifyDataSetChanged();
					return;
				}
				boolean played = HostDirective.PLAYBACK.equals(word);
				rows.add(row(NOTES_ROW, getString(R.string.microphone_notes),
						unable != null ? unable : getString(played
								? R.string.playback_notes_rationale
								: R.string.microphone_notes_rationale),
						unable != null));
				rows.add(row(SAMPLES_ROW,
						getString(R.string.microphone_samples), getString(played
								? R.string.playback_samples_rationale
								: R.string.microphone_samples_rationale), false));
				none.setVisibility(View.GONE);
				adapter.notifyDataSetChanged();
			}

			@Override
			public void onNone(@NonNull String why) {
				if (folder.inputs() == null && rows.isEmpty()) {
					none.setText(why);
					none.setVisibility(View.VISIBLE);
				}
			}
		});
		// A shader is made to sound here, also from a file it includes.
		if (HostDirective.SOUND.equals(word)) {
			folder.running((project, running, text) -> {
				// A sound that runs by itself gets none.
				if (NewSound.in(text, running) != null ||
						!NewSound.isSound(text)) {
					this.running = running;
					HostDirective sound = NewSound.in(text, running);
					rows.add(0, songRow(project, running, sound));
					if (!NewSound.isSong(sound)) {
						rows.add(0, soundRow(project, running, sound,
								unable));
					}
					none.setVisibility(View.GONE);
					adapter.notifyDataSetChanged();
				}
			});
		}
		return view;
	}

	@NonNull
	private Map<String, String> soundRow(@NonNull OpenProject project,
			@NonNull ProjectPath running, @Nullable HostDirective sound,
			@Nullable String unable) {
		String name = running.getFileName();
		String rationale = unable != null ? unable
				: project.isSingleFile()
				? getString(R.string.sound_new_single, name)
				: sound == null
				? getString(R.string.sound_new_rationale, name)
				: sound.paths().isEmpty()
				// What is wrong with its line, where a tap goes.
				? SaidWords.of(requireContext(), sound.diagnostics().get(0))
				: getString(R.string.sound_has, name,
						sound.paths().get(0).getFileName());
		return row(SOUND_ROW, getString(sound != null
						? R.string.sound_open : R.string.sound_new), rationale,
				unable != null || project.isSingleFile());
	}

	@NonNull
	private Map<String, String> songRow(@NonNull OpenProject project,
			@NonNull ProjectPath running, @Nullable HostDirective sound) {
		String name = running.getFileName();
		boolean another = NewSound.isSong(sound);
		return row(SONG_ROW, getString(another ? R.string.song_another
						: R.string.song_new), project.isSingleFile()
						? getString(R.string.sound_new_single, name)
						: another ? getString(R.string.sound_has, name,
								sound.paths().get(0).getFileName())
						: getString(R.string.song_new_rationale, name),
				project.isSingleFile());
	}

	// A dead row says why and takes no tap.
	@NonNull
	private static Map<String, String> row(@NonNull String row,
			@NonNull String name, @NonNull String rationale, boolean dead) {
		Map<String, String> values = new HashMap<>();
		values.put(ROW, row);
		values.put("name", name);
		values.put("rationale", rationale);
		if (dead) {
			values.put(DEAD, row);
		}
		return values;
	}

	/** The pass of Notes for that word, as LibraryAdding names it. */
	@NonNull
	public static String notes(@NonNull String word) {
		return LibraryAdding.pass("spectrum", switch (word) {
			case HostDirective.PLAYBACK -> "notes-playback.frag";
			case HostDirective.SOUND -> "notes-sound.frag";
			default -> "notes.frag";
		});
	}

	/** The pass of spectrum that takes the sound of that word apart. */
	@NonNull
	public static String transform(@NonNull String word) {
		return HostDirective.PLAYBACK.equals(word) ? "fft-playback.frag"
				: "fft.frag";
	}

	/** The line Samples adds for a word. */
	@NonNull
	public static String samples(@NonNull String word) {
		return "uniform highp sampler2D " + word + ";";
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
