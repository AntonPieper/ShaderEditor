package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** A project in a folder, for tests of other packages; its tasks run when asked. */
public final class ProjectOnDisk {
	public final OpenProject project;
	private final Steps steps = new Steps();
	private final File root;

	// files: paths and texts in turn.
	public ProjectOnDisk(File folder, String... files) throws IOException {
		root = new File(folder, "project");
		for (int i = 0; i < files.length; i += 2) {
			File file = new File(root, files[i]);
			file.getParentFile().mkdirs();
			Files.write(file.toPath(),
					files[i + 1].getBytes(StandardCharsets.UTF_8));
		}
		ProjectSessions sessions = new ProjectSessions(
				new File(folder, "sessions"));
		project = OpenProject.open(sessions.open(new ProjectSessions.Locator(
						ProjectSessions.Kind.DIRECTORY, root.getPath())),
				new DirectoryProjectFiles(root), null, null, sessions,
				steps.worker, steps.main, steps.timers,
				OpenProject.MAX_BUDGET);
	}

	public void settle() {
		steps.settle();
	}

	// Run path, and read what it names.
	public void build(ProjectPath path) {
		project.runThisFile(path);
		project.prepare(BuiltinNames.ALL, build -> {
		});
		settle();
	}

	// Asked whenever the project changed after a move until one is delivered,
	// as the editor does.
	public List<OpenProject.Build> buildOnChange() {
		List<OpenProject.Build> builds = new ArrayList<>();
		project.setListener(steps.main, () -> {
			if (builds.isEmpty() && !project.events(0).isEmpty()) {
				project.prepare(BuiltinNames.ALL, builds::add);
			}
		});
		return builds;
	}

	public boolean has(String path) {
		return new File(root, path).exists();
	}
}
