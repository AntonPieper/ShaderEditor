package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.PassOutputs;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The names of the out variables of the passes, for the completion of
// output=. A pass is read once, off the main thread, and a one that cannot
// be read is not asked for again until forget(): its end must not be what
// asks. The names are made again only when the text is another.
final class PassNames {
	// The text of a file in memory: which document it is, its revision.
	record Text(@NonNull Object document, int revision,
			@NonNull Content text) {
	}

	interface Content {
		String get();
	}

	interface Files {
		// Null while the file is not in memory.
		@Nullable
		Text text(@NonNull ProjectPath path);

		// Reads the file, then done, whether it could be read or not.
		void load(@NonNull ProjectPath path, @NonNull Runnable done);
	}

	private record Kept(Object document, int revision, List<String> names) {
	}

	private final Files files;
	private final Set<ProjectPath> reading = new HashSet<>();
	private final Map<ProjectPath, Kept> kept = new HashMap<>();

	PassNames(@NonNull Files files) {
		this.files = files;
	}

	// changed runs when a file asked for was read and is there to ask again.
	@NonNull
	List<String> of(@NonNull ProjectPath path, @NonNull Runnable changed) {
		Text text = files.text(path);
		if (text != null) {
			Kept held = kept.get(path);
			if (held == null || held.document != text.document ||
					held.revision != text.revision) {
				held = new Kept(text.document, text.revision,
						PassOutputs.names(text.text.get()));
				kept.put(path, held);
			}
			return held.names;
		} else if (reading.add(path)) {
			files.load(path, () -> {
				if (files.text(path) != null) {
					changed.run();
				}
			});
		}
		return List.of();
	}

	void forget() {
		reading.clear();
		kept.clear();
	}
}
