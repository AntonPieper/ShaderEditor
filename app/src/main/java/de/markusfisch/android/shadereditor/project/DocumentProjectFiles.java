package de.markusfisch.android.shadereditor.project;

import java.io.IOException;
import java.util.List;

import de.markusfisch.android.shadereditor.project.DocumentResolver.Document;

/**
 * A project of one document opened on its own, without a folder. The
 * document is its only file, at a path made from its name, and the
 * running shader whatever that name is. There is no manifest; every
 * other path fails with a reason that asks for the folder: the grant of
 * a document reaches no other document, so no parent is guessed.
 */
public final class DocumentProjectFiles implements ProjectStore {
	public static final String OPEN_FOLDER =
			Said.of(Said.Kind.OPEN_FOLDER_TO_LOAD).english();
	static final String LOST_FILE =
			Said.of(Said.Kind.LOST_FILE).english();
	private static final Said LOST = Said.of(Said.Kind.LOST_FILE);

	private final DocumentResolver resolver;
	private final String id;
	private final ProjectPath path;
	private final boolean writable;

	// writable: the grant allows writing.
	public DocumentProjectFiles(DocumentResolver resolver, String id,
			String name, boolean writable) {
		this.resolver = resolver;
		this.id = id;
		this.path = path(name);
		this.writable = writable;
	}

	// Characters a path cannot hold replaced, prefixed with '_' when it
	// would still not be a plain file name, like ".." or "c:x".
	public static ProjectPath path(String name) {
		StringBuilder sb = new StringBuilder();
		for (char c : StoreProblem.nfc(name != null ? name : "")
				.toCharArray()) {
			sb.append(c == '/' || c == '\\' || c == '"' ||
					Character.isISOControl(c) ? '_' : c);
		}
		String text = sb.length() > 0 ? sb.toString() : "shader" + ShaderLanguage.PASS;
		ProjectParseResult<ProjectPath> parsed = ProjectPath.parse(text);
		return parsed.isSuccess() && parsed.value().toString().equals(text)
				? parsed.value()
				: ProjectPath.parse("_" + text).value();
	}

	// The running shader.
	public ProjectPath getPath() {
		return path;
	}

	// At most writing, since it has no folder to change.
	@Override
	public Offers offers(ProjectPath path) {
		if (!this.path.equals(path)) {
			return Offers.NONE;
		}
		try {
			return SafProjectFiles.offers(resolver.document(id),
					writable).write()
					? new Offers(true, false, false, false, false)
					: Offers.NONE;
		} catch (IOException | RuntimeException e) {
			return Offers.NONE;
		}
	}

	@Override
	public Read read(ProjectPath path) {
		return read(path, Long.MAX_VALUE);
	}

	@Override
	public String noProject() {
		return OPEN_FOLDER;
	}

	// Nothing beside the document can be reached, so nothing is there.
	@Override
	public boolean exists(ProjectPath path) {
		return this.path.equals(path);
	}

	@Override
	public Read read(ProjectPath path, long limit) {
		if (!this.path.equals(path)) {
			// A lone document has no manifest beside it.
			return ProjectManifest.FILE.equals(path)
					? null
					: new Failed(Said.of(
							Said.Kind.OPEN_FOLDER_TO_LOAD));
		}
		try {
			byte[] bytes = resolver.read(id, limit);
			return bytes != null
					? new Content(bytes, ProjectFiles.revision(bytes))
					: new Failed(TOO_LARGE);
		} catch (IOException | RuntimeException e) {
			return new Failed(SafProjectFiles.said(e, LOST));
		} catch (OutOfMemoryError e) {
			return new Failed(NO_MEMORY);
		}
	}

	@Override
	public Listing list(ProjectPath folder) {
		return folder == null
				? new Entries(List.of(new Entry(path.toString(), false)))
				: new Unlisted(Said.of(Said.Kind.OPEN_FOLDER_TO_LOAD));
	}

	@Override
	public Change write(ProjectPath path, byte[] bytes,
			String expectedRevision) {
		if (!this.path.equals(path)) {
			return openFolder();
		}
		try {
			Document document = resolver.document(id);
			if (!SafProjectFiles.offers(document, writable).write()) {
				return new Refused(Refusal.UNSUPPORTED,
						Said.of(Said.Kind.READ_ONLY_FILE));
			} else if (!SafProjectFiles.isAt(resolver, id, expectedRevision)) {
				return new Refused(Refusal.CONFLICT, Said.of(expectedRevision == null
						? Said.Kind.FILE_EXISTS
						: Said.Kind.FILE_CHANGED));
			}
			SafProjectFiles.write(resolver, id, out -> out.write(bytes), LOST);
			return new Done(ProjectFiles.revision(bytes));
		} catch (IOException | RuntimeException e) {
			return SafProjectFiles.refused(e, LOST);
		}
	}

	@Override
	public Change createFolder(ProjectPath folder) {
		return openFolder();
	}

	@Override
	public Change rename(ProjectPath from, ProjectPath to) {
		return openFolder();
	}

	@Override
	public Change delete(ProjectPath path) {
		return openFolder();
	}

	private static Change openFolder() {
		return new Refused(Refusal.UNSUPPORTED,
				Said.of(Said.Kind.OPEN_FOLDER_TO_CHANGE));
	}
}
