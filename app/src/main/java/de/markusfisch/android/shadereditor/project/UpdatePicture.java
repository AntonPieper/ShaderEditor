package de.markusfisch.android.shadereditor.project;

import java.io.File;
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
	// Likewise, but too large to be held: read where they lie.
	private final Map<ProjectPath, File> whole = new HashMap<>();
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
		return new UpdatePicture(copy, compared.half(),
				compared.take().written()).with(stored,
				compared.take().clashes());
	}

	/** As that, of an update by a ZIP, which lies in from. */
	public static UpdatePicture of(ProjectStore stored, ZipFound zip,
			Unzip from) throws LibraryAdding.Refused {
		Map<ProjectPath, File> whole = new HashMap<>();
		Map<ProjectPath, byte[]> written = new HashMap<>();
		for (Map.Entry<String, LibraryUpdate.State> file :
				zip.update().files().entrySet()) {
			byte[] comes = zip.update().merged().files().get(file.getKey());
			if (file.getValue() != LibraryUpdate.State.KEPT &&
					(comes == null || !ZipUpdate.isWhole(comes))) {
				written.put(LibraryUpdate.below(zip.folder(), file.getKey()),
						comes);
			} else if (file.getValue() != LibraryUpdate.State.KEPT &&
					ZipUpdate.takes(comes, zip.zip(), file.getKey())) {
				whole.put(LibraryUpdate.below(zip.folder(), file.getKey()),
						from.file(file.getKey()));
			}
		}
		UpdatePicture picture = new UpdatePicture(zip.folder(),
				zip.update().half(), written);
		picture.whole.putAll(whole);
		return picture.with(stored, zip.clashes());
	}

	private UpdatePicture with(ProjectStore stored,
			List<HalfUpdate.Clash> clashes) throws LibraryAdding.Refused {
		for (HalfUpdate.Clash clash : clashes) {
			byte[] was = clash.isText()
					? half.was(stored, clash.file()) : null;
			if (was != null) {
				ProjectPath at = half.merged(clash.file());
				texts.put(HalfUpdate.target(at), new Text(at, clash, was));
			}
		}
		return this;
	}

	ProjectPath copy() {
		return copy;
	}

	/** Whether one of read, by a build over this, is other than without. */
	boolean changes(List<SourceAssembly.Dependency> read) {
		for (SourceAssembly.Dependency one : read) {
			if (written.containsKey(one.path()) ||
					whole.containsKey(one.path()) ||
					texts.containsKey(one.path())) {
				return true;
			}
		}
		return false;
	}

	/** files, the editor's, with the library as Update would leave it. */
	ProjectFiles over(ProjectFiles files) {
		return new ProjectFiles() {
			// Null for a file that is none of whole, or went with the ZIP.
			private ProjectFiles at(ProjectPath path) {
				File file = whole.get(path);
				return file != null && file.isFile()
						? new DirectoryProjectFiles(file.getParentFile())
						: null;
			}

			private ProjectPath in(ProjectPath path) {
				return ProjectPath.of(whole.get(path).getName());
			}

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
				return at(path) != null ? at(path).read(in(path))
						: files.read(path);
			}

			@Override
			public Read read(ProjectPath path, long limit) {
				return texts.containsKey(path) || written.containsKey(path)
						? ProjectFiles.super.read(path, limit)
						: at(path) != null ? at(path).read(in(path), limit)
						: files.read(path, limit);
			}

			@Override
			public byte[] head(ProjectPath path, int count) {
				return texts.containsKey(path) || written.containsKey(path)
						? ProjectFiles.super.head(path, count)
						: at(path) != null ? at(path).head(in(path), count)
						: files.head(path, count);
			}

			@Override
			public String digest(ProjectPath path) {
				return texts.containsKey(path) || written.containsKey(path)
						? ProjectFiles.super.digest(path)
						: at(path) != null ? at(path).digest(in(path))
						: files.digest(path);
			}

			@Override
			public boolean exists(ProjectPath path) {
				return written.containsKey(path) ? written.get(path) != null
						: at(path) != null || files.exists(path);
			}

			@Override
			public boolean marks(ProjectPath path) {
				return written.containsKey(path) ? written.get(path) != null
						: at(path) != null || files.marks(path);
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
