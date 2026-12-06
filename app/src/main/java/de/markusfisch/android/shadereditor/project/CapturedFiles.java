package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads each file of one build once and keeps a copy of its bytes, so
 * every consumer sees the same bytes even if the provider changes its
 * array later. The build's file limit is checked here: a file beyond it
 * is not read and fails with that reason.
 */
final class CapturedFiles implements ProjectFiles {
	private final Map<ProjectPath, Read> captured = new HashMap<>();
	private final Map<ProjectPath, Content> contents = new LinkedHashMap<>();
	private final List<SourceAssembly.Dependency> dependencies =
			new ArrayList<>();
	private final ProjectFiles files;
	private final int limit;
	private int reads;

	// What the message for a file that is not there starts with.
	static final String NOT_FOUND = "File not found: ";

	CapturedFiles(ProjectFiles files, ProjectLimits limits) {
		this.files = files;
		this.limit = limits.filesRead();
	}

	// For the user; null when read found content.
	static String problem(ProjectPath path, Read read) {
		if (read instanceof Content) {
			return null;
		} else if (read == null) {
			return NOT_FOUND + path;
		}
		return "Could not read " + path + (read instanceof Failed failed
				? ": " + failed.reason()
				: "");
	}

	@Override
	public Read read(ProjectPath path) {
		if (captured.containsKey(path)) {
			return captured.get(path);
		}
		Read read;
		if (reads < limit) {
			++reads;
			read = files.read(path);
		} else {
			read = new Failed("the build reads more than the limit of " +
					limit + " files");
		}
		String revision = null;
		if (read instanceof Content content) {
			Content copy = new Content(content.bytes().clone(),
					content.revision());
			contents.put(path, copy);
			revision = copy.revision();
			read = copy;
		}
		captured.put(path, read);
		dependencies.add(new SourceAssembly.Dependency(path, revision));
		return read;
	}

	// In order; a null revision: absent or unreadable.
	List<SourceAssembly.Dependency> dependencies() {
		return List.copyOf(dependencies);
	}

	Map<ProjectPath, Content> contents() {
		return contents;
	}
}
