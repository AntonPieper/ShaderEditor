package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;

/**
 * What the app does of a sheet's button, on a store alone: all is noted, the
 * files, the manifest's lines, the end.
 */
final class Applying {
	private Applying() {
	}

	static UpdateLog take(ProjectStore files, LibraryUpdate.Compared compared,
			boolean keep) throws Exception {
		UpdateLog.begin(files, compared, compared.take(), keep);
		return goOn(files, compared.copy());
	}

	static UpdateLog put(ProjectStore files, LibraryUpdate.Compared compared,
			boolean keep) throws Exception {
		UpdateLog.begin(files, compared, compared.put(), keep);
		return goOn(files, compared.copy());
	}

	/** What the next look does first where one was cut off. */
	static UpdateLog goOn(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused, LibraryUpdate.Half {
		UpdateLog log = UpdateLog.finish(files, copy);
		ProjectPath manifest = LibraryUpdate.manifestOf(copy);
		if (files.read(manifest) instanceof ProjectFiles.Content content) {
			String there = SourceText.decode(content.bytes());
			String text = LibraryAdding.named(there, manifest, log.names(
					LibraryAdding.entries(there, manifest)));
			if (!text.equals(there)) {
				files.write(manifest, text.getBytes(StandardCharsets.UTF_8),
						content.revision());
			}
		}
		log.end(files);
		return log;
	}

	/** As the editor saves it. */
	static void save(ProjectStore files, ProjectPath path, String text) {
		assertTrue(files.write(path, text.getBytes(StandardCharsets.UTF_8),
				files.read(path) instanceof ProjectFiles.Content content
						? content.revision() : null)
				instanceof ProjectStore.Done);
	}

	/** Why it could not be undone, or null. */
	static Said undo(ProjectStore files, UpdateLog log, ProjectPath copy) {
		try {
			log.undo(files);
			goOn(files, copy);
			return null;
		} catch (LibraryAdding.Refused e) {
			return e.said();
		} catch (LibraryUpdate.Half e) {
			return e.said();
		}
	}
}
