package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
	private final ProjectFiles files;
	private final int limit;
	private int reads;

	// What the message for a file that is not there starts with.
	static final String NOT_FOUND = "File not found: ";
	// What follows it where an input's file has a word as its name.
	static final String WITHOUT_QUOTES = " (the %s is read without quotes)";

	CapturedFiles(ProjectFiles files, ProjectLimits limits) {
		this.files = files;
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
		dependencies.add(new SourceAssembly.Dependency(path, revision));
		return read;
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
