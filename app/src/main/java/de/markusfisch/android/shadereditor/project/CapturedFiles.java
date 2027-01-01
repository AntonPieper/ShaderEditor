package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.opengl.ExrFile;

/**
 * Reads each file of one build once and keeps what it read, so every
 * consumer sees the same bytes, which nobody changes. The build's file
 * limit is checked here: a file beyond it is not read and fails with that
 * reason.
 */
final class CapturedFiles implements ProjectFiles {
	private final Map<ProjectPath, Read> captured = new HashMap<>();
	private final Map<ProjectPath, Content> contents = new LinkedHashMap<>();
	private final List<SourceAssembly.Dependency> dependencies =
			new ArrayList<>();
	private final ProjectFiles stored;
	private final ProjectFiles files;
	private final int limit;
	private int reads;

	// What the message for a file that is not there starts with.
	static final String NOT_FOUND = "File not found: ";

	CapturedFiles(ProjectFiles files, ProjectLimits limits) {
		stored = files;
		this.files = files.walk();
		this.limit = limits.filesRead();
	}

	// For the user; null when read found content.
	static String problem(ProjectPath path, Read read) {
		return read instanceof Content ? null : said(path, read).english();
	}

	// As problem, for a screen. read is no content.
	static Said said(ProjectPath path, Read read) {
		if (read == null) {
			return Said.of(Said.Kind.FILE_NOT_FOUND, path.toString());
		}
		return read instanceof Failed failed
				? Said.of(Said.Kind.NOT_READ_SAYS, path.toString(),
						failed.said())
				: Said.of(Said.Kind.NOT_READ, path.toString());
	}

	@Override
	public Read read(ProjectPath path) {
		if (captured.containsKey(path)) {
			return captured.get(path);
		}
		Read read;
		if (reads < limit) {
			++reads;
			read = exact(path, files.read(path));
		} else {
			read = new Failed(Said.of(Said.Kind.READ_LIMIT, limit));
		}
		return capture(path, read);
	}

	// read, but of an OpenEXR file larger than any other may be only the first
	// bytes: a build would hold it beside its texture. Its revision is of all,
	// but where the head tells that no texture is made of it.
	private Read exact(ProjectPath path, Read read) {
		if (read instanceof Content content ? content.whole() != null ||
				content.bytes().length <= Document.MAX_BYTES
				: !(read instanceof Failed failed &&
						TOO_LARGE.equals(failed.said()))) {
			return read;
		}
		byte[] head = files.head(path, FileKind.EXR_HEAD);
		if (head == null || !FileKind.EXR.equals(FileKind.picture(head))) {
			return read;
		}
		boolean taken = ExrFile.isTaken(head);
		String revision = taken ? files.digest(path)
				: ProjectFiles.revision(head);
		return revision == null ? read : new Content(head, revision, null,
				() -> {
					Read all = stored.read(path, FileKind.EXR_MOST);
					// The build was made for the numbers of the other file.
					return taken && all instanceof Content whole &&
							!whole.revision().equals(revision)
							? new Failed(Said.of(Said.Kind.FILE_CHANGED))
							: all;
				});
	}

	// As read, but of a sound file only the first bytes: every build would
	// read some MB else, and only who plays it needs them.
	Read readSound(ProjectPath path) {
		if (captured.containsKey(path) || reads >= limit) {
			return read(path);
		}
		++reads;
		byte[] head = files.head(path, FileKind.SOUND_HEAD);
		if (head == null || !FileKind.isSound(head)) {
			return capture(path, files.read(path, FileKind.SOUND_MOST));
		}
		return capture(path, new Content(head, ProjectFiles.revision(head),
				null, head.length < FileKind.SOUND_HEAD ? null
				: () -> stored.read(path, FileKind.SOUND_MOST)));
	}

	private Read capture(ProjectPath path, Read read) {
		String revision = null;
		if (read instanceof Content content) {
			contents.put(path, content);
			revision = content.revision();
		}
		captured.put(path, read);
		dependencies.add(new SourceAssembly.Dependency(path, revision));
		return read;
	}

	// Whether they are a shader of the database, as in a release.
	boolean ofDatabase() {
		return stored instanceof DatabaseProjectFiles;
	}

	@Override
	public String noProject() {
		return files.noProject();
	}

	// A dependency by its presence alone, also where it is read as well.
	@Override
	public boolean marks(ProjectPath path) {
		SourceAssembly.Dependency marker = new SourceAssembly.Dependency(
				path, SourceAssembly.Dependency.MARKS);
		boolean there = exists(path);
		if (there && !dependencies.contains(marker)) {
			dependencies.add(marker);
		}
		return there;
	}

	// Whether there is a file at path, readable or not, without it being a
	// file of the build: it is not captured, counted or listed as a
	// dependency.
	@Override
	public boolean exists(ProjectPath path) {
		return captured.containsKey(path)
				? captured.get(path) != null
				: files.exists(path);
	}

	// In order; a null revision: absent or unreadable.
	List<SourceAssembly.Dependency> dependencies() {
		return List.copyOf(dependencies);
	}

	Map<ProjectPath, Content> contents() {
		return contents;
	}
}
