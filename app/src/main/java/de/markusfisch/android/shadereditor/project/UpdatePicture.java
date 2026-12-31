package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A library with an update that waits, as Update would leave it now, for the
 * picture to run while one of its texts is in the editor (SPEC 8.1). What it
 * is made of is read once; the texts are read by every build, so typing shows.
 * Nothing of it is written.
 */
public final class UpdatePicture {
	// A file that is decided in its text, which was made of was.
	private record Text(ProjectPath at, HalfUpdate.Clash clash, byte[] was) {
	}

	private final ProjectPath copy;
	private final HalfUpdate half;
	// What Update writes; null: the file goes.
	private final Map<ProjectPath, byte[]> written;
	// By the files of the copy.
	private final Map<ProjectPath, Text> texts = new HashMap<>();

	private UpdatePicture(ProjectPath copy, HalfUpdate half,
			Map<ProjectPath, byte[]> written) {
		this.copy = copy;
		this.half = half;
		this.written = written;
	}

	/**
	 * Of the update that the text at path is of, or null. stored are the
	 * files as stored, folder their texts as the editor has them. On the
	 * projects' queue.
	 */
	public static UpdatePicture of(ProjectStore stored,
			OpenProject.FolderTexts folder, ProjectPath path)
			throws LibraryAdding.Refused {
		ProjectPath copy = HalfUpdate.copyOf(path);
		LibraryUpdate.Compared compared = copy == null ? null
				: LibraryUpdate.waiting(stored, folder, copy,
						System.currentTimeMillis());
		if (compared == null) {
			return null;
		}
		UpdatePicture picture = new UpdatePicture(copy, compared.half(),
				compared.take().written());
		for (HalfUpdate.Clash clash : compared.take().clashes()) {
			byte[] was = clash.isText()
					? compared.half().was(stored, clash.file()) : null;
			if (was != null) {
				ProjectPath at = compared.half().merged(clash.file());
				picture.texts.put(HalfUpdate.target(at),
						new Text(at, clash, was));
			}
		}
		return picture;
	}

	ProjectPath copy() {
		return copy;
	}

	/** Whether one of read, by a build over this, is other than without. */
	boolean changes(List<SourceAssembly.Dependency> read) {
		for (SourceAssembly.Dependency one : read) {
			if (written.containsKey(one.path()) ||
					texts.containsKey(one.path())) {
				return true;
			}
		}
		return false;
	}

	/** files, the editor's, with the library as Update would leave it. */
	ProjectFiles over(ProjectFiles files) {
		return new ProjectFiles() {
			@Override
			public ProjectFiles walk() {
				return over(files.walk());
			}

			@Override
			public Read read(ProjectPath path) {
				Text text = texts.get(path);
				if (text != null &&
						files.read(text.at()) instanceof Content typed) {
					return content(half.result(text.clash(), text.was(),
							typed.bytes()));
				} else if (written.containsKey(path)) {
					byte[] bytes = written.get(path);
					return bytes != null ? content(bytes) : null;
				}
				return files.read(path);
			}

			@Override
			public Read read(ProjectPath path, long limit) {
				return texts.containsKey(path) || written.containsKey(path)
						? ProjectFiles.super.read(path, limit)
						: files.read(path, limit);
			}

			@Override
			public byte[] head(ProjectPath path, int count) {
				return texts.containsKey(path) || written.containsKey(path)
						? ProjectFiles.super.head(path, count)
						: files.head(path, count);
			}

			@Override
			public boolean exists(ProjectPath path) {
				return written.containsKey(path) ? written.get(path) != null
						: files.exists(path);
			}

			@Override
			public boolean marks(ProjectPath path) {
				return written.containsKey(path) ? written.get(path) != null
						: files.marks(path);
			}

			@Override
			public String noProject() {
				return files.noProject();
			}
		};
	}

	private static ProjectFiles.Content content(byte[] bytes) {
		return new ProjectFiles.Content(bytes, ProjectFiles.revision(bytes));
	}

	/**
	 * diagnostics, those in a file that has a text in that text: its lines
	 * have the same numbers.
	 */
	List<ProjectDiagnostic> placed(List<ProjectDiagnostic> diagnostics) {
		List<ProjectDiagnostic> placed = new ArrayList<>(diagnostics.size());
		for (ProjectDiagnostic one : diagnostics) {
			Text text = texts.get(one.file());
			placed.add(text != null ? one.at(text.at(), one.line()) : one);
		}
		return placed;
	}
}
