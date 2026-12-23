package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
	// The dependencies that were only asked whether they are there, by
	// their place in the list.
	private final Map<ProjectPath, Integer> looked = new HashMap<>();
	// Looked for after they were read.
	private final Set<ProjectPath> marks = new HashSet<>();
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
			contents.put(path, content);
			revision = content.revision();
		}
		captured.put(path, read);
		SourceAssembly.Dependency used =
				new SourceAssembly.Dependency(path, revision);
		Integer before = looked.remove(path);
		if (before == null) {
			dependencies.add(used);
		} else {
			dependencies.set(before, used);
		}
		return read;
	}

	@Override
	public Top top() {
		return files.top();
	}

	// A file of the build by its presence alone: not read or counted.
	@Override
	public boolean look(ProjectPath path) {
		if (captured.containsKey(path)) {
			marks.add(path);
			return captured.get(path) != null;
		}
		boolean there = files.exists(path);
		if (!looked.containsKey(path)) {
			looked.put(path, dependencies.size());
			dependencies.add(new SourceAssembly.Dependency(path,
					there ? SourceAssembly.Dependency.PRESENT : null));
		}
		return there;
	}

	// Whether a search for a project folder asked for path, read before.
	boolean marked(ProjectPath path) {
		return marks.contains(path);
	}

	// Whether the build never read path, only looked whether it is there.
	boolean lookedOnly(ProjectPath path) {
		return looked.containsKey(path);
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
