package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ConflictWords;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.StoredMerge;
import de.markusfisch.android.shadereditor.widget.CodeView;

/**
 * The file in the editor, merged with what another app stored: its
 * conflicts are decided in the text, see {@link Deciding}, which alone says
 * that there is such a merge, see {@link StoredMerge}.
 */
final class MergeWithStored implements FileMerge {
	// There is no text before both: nothing is known of their words.
	private static final Texts NONE = () -> new ConflictWords(null, "", "");

	private final Activity activity;
	private final ProjectFileManager.Listener listener;
	private final Deciding deciding;
	@Nullable
	private ProjectFile file;
	// What ends its marks; stays once all are decided, until it is saved
	// or left. Null without a merge.
	@Nullable
	private String name;
	// The text last looked at, and what was found.
	@Nullable
	private Text read;
	@Nullable
	private String open;

	MergeWithStored(@NonNull Activity activity,
			@NonNull ProjectFileManager.Listener listener) {
		this.activity = activity;
		this.listener = listener;
		deciding = new Deciding(activity, new Deciding.Host() {
			// There is no other file to go to.
			@Override
			public void edit(@NonNull ProjectPath path) {
			}

			@Nullable
			@Override
			public CodeView code() {
				return activity.findViewById(R.id.code_view);
			}

			@Override
			public boolean isCodeCovered() {
				return listener.isCodeCovered();
			}
		}, work -> work.accept(file != null ? file.getProject() : null));
	}

	/** The editor shows file, or none, as its project knows it now. */
	void look(@Nullable ProjectFile file) {
		this.file = file;
		Document document = file != null
				? file.getProject().document(file.getPath())
				: null;
		String before = name;
		if (deciding.setShown(document != null ? file.getPath() : null,
				false)) {
			before = name = null;
		}
		Text text = deciding.path() != null ? document.text() : null;
		if (text != read) {
			read = text;
			open = text != null ? StoredMerge.open(text) : null;
		}
		if (text == null || file.getProject().isMerging(file.getPath())) {
			name = null;
		} else if (open != null) {
			name = open;
		} else if (file.outside() != null) {
			// Undone: the bar above the code asks again.
			name = null;
		}
		if (name == null ? before != null : !name.equals(before)) {
			deciding.show(name != null ? this : null);
		}
	}

	void showFirst() {
		deciding.showFirst();
	}

	@NonNull
	@Override
	public Side yours() {
		return new Side(activity.getString(R.string.merge_yours),
				R.drawable.ic_phone, "", false);
	}

	@NonNull
	@Override
	public Side theirs() {
		return new Side(activity.getString(R.string.merge_file),
				R.drawable.ic_folder, "", false);
	}

	@NonNull
	@Override
	public Texts texts() {
		return NONE;
	}

	@NonNull
	@Override
	public String name() {
		return name;
	}

	// Any other marks were in the text before.
	@Override
	public boolean isSettled() {
		return true;
	}

	@Override
	public boolean isAlone() {
		return true;
	}

	@NonNull
	@Override
	public String onwards() {
		return activity.getString(R.string.save_shader);
	}

	@Override
	public void goOn() {
		name = null;
		deciding.show(null);
		listener.onWritten(file, Collections.singleton(file.getPath()));
		listener.onSaved(1);
	}

	// Not offered of a file that is alone.

	@Override
	public void settle() {
	}

	@Override
	public void showFiles() {
	}

	@Override
	public void bringBack() {
	}
}
