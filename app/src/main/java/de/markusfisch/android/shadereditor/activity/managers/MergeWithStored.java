package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.StoredMerge;
import de.markusfisch.android.shadereditor.view.MenuFocus;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * The file in the editor, merged with what another app stored: its
 * conflicts are decided in the text, see {@link Deciding}, which alone says
 * that there is such a merge, see {@link StoredMerge}.
 */
final class MergeWithStored implements FileMerge {
	private final Activity activity;
	private final ProjectFileManager.Listener listener;
	private final Deciding deciding;
	@Nullable
	private ProjectFile file;
	// What ends its marks; stays once all are decided, until it is saved
	// or left. Null without a merge.
	@Nullable
	private String name;
	// Of the merge of that name.
	private Texts texts;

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
		String open = deciding.path() != null
				? file.getProject().openMerge(file.getPath())
				: null;
		if (deciding.path() == null || file.getProject().isMerging(file.getPath())) {
			name = null;
		} else if (open != null) {
			name = open;
		} else if (file.outside() != null) {
			// All is decided, and the bar above the code asks again.
			name = null;
		}
		if (name == null ? before != null : !name.equals(before)) {
			texts = open != null
					? file.getProject().mergeWords(file.getPath())::read
					: null;
			deciding.show(name != null ? this : null);
		}
	}

	/**
	 * Say what a merge just made took from the file, and go to its first
	 * conflict, whoever asked for it.
	 */
	void showNew() {
		if (file == null || !file.getProject().showsMerge(file.getPath())) {
			return;
		}
		String taken = taken();
		if (name == null) {
			// The bar with the button is gone.
			MenuFocus.point(activity.findViewById(R.id.code_view));
			String merged = activity.getString(R.string.merge_done);
			Message.show(activity, taken.isEmpty()
					? merged
					: merged + ". " + taken);
			return;
		}
		if (!taken.isEmpty()) {
			Message.show(activity, taken);
		}
		deciding.showFirst();
	}

	private String taken() {
		int taken = file.getProject().takenByMerge(file.getPath());
		return taken > 0
				? activity.getResources().getQuantityString(
						R.plurals.merge_taken, taken, taken)
				: "";
	}

	@NonNull
	@Override
	public String took() {
		String taken = taken();
		return taken.isEmpty() ? taken : " · " + taken;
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
		return texts;
	}

	@NonNull
	@Override
	public String name() {
		return name;
	}

	@NonNull
	@Override
	public Set<String> own() {
		return StoredMerge.own(file.getProject().document(file.getPath())
				.text());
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
		// Undo may have brought marks back while it was written.
		look(file);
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
