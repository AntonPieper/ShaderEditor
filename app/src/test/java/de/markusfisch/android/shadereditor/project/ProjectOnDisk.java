package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** A project in a folder, for tests of other packages; its tasks run when asked. */
public final class ProjectOnDisk {
	public OpenProject project;
	private final Steps steps = new Steps();
	private final File root;
	private final File sessionsFolder;
	private final long budget;

	// files: paths and texts in turn.
	public ProjectOnDisk(File folder, String... files) throws IOException {
		this(folder, OpenProject.MAX_BUDGET, files);
	}

	// The documents besides the shown one may take budget bytes.
	public ProjectOnDisk(File folder, long budget, String... files)
			throws IOException {
		this.budget = budget;
		sessionsFolder = new File(folder, "sessions");
		root = new File(folder, "project");
		for (int i = 0; i < files.length; i += 2) {
			File file = new File(root, files[i]);
			file.getParentFile().mkdirs();
			Files.write(file.toPath(),
					files[i + 1].getBytes(StandardCharsets.UTF_8));
		}
		project = open();
	}

	private OpenProject open() {
		ProjectSessions sessions = new ProjectSessions(sessionsFolder);
		return OpenProject.open(sessions.open(new ProjectSessions.Locator(
						ProjectSessions.Kind.DIRECTORY, root.getPath())),
				counted(new DirectoryProjectFiles(root)), null, null, sessions,
				steps.worker, steps.main, steps.timers, budget, null);
	}

	// files, those of the project, with the updates that wait beside them.
	// full: the app's storage has no room.
	public ProjectStore updating(ProjectStore files, boolean full) {
		FaultyDisk disk = new FaultyDisk();
		disk.full = full;
		ProjectSessions sessions = new ProjectSessions(sessionsFolder);
		sessions.disk = disk;
		return WaitingUpdates.in(files, sessions.updates(project.id()));
	}

	/** What storage was asked, by the method. */
	public final Map<String, Integer> asked = new ConcurrentHashMap<>();

	private ProjectStore counted(ProjectStore store) {
		return (ProjectStore) Proxy.newProxyInstance(
				ProjectStore.class.getClassLoader(),
				new Class<?>[]{ProjectStore.class}, (proxy, method, args) -> {
					asked.merge(method.getName(), 1, Integer::sum);
					Object said;
					try {
						said = method.invoke(store, args);
					} catch (InvocationTargetException e) {
						throw e.getCause();
					}
					return method.getName().equals("walk")
							? counted((ProjectStore) said) : said;
				});
	}

	// What waits for a moment, as the journals do, ran.
	public void later() {
		steps.later.run();
		settle();
	}

	// The timers of the journals ran, then the process dies and the app
	// starts again.
	public OpenProject restart() {
		later();
		steps.worker.clear();
		steps.main.clear();
		steps.later.clear();
		project = open();
		return project;
	}

	public String stored(String path) throws IOException {
		return new String(Files.readAllBytes(new File(root, path).toPath()),
				StandardCharsets.UTF_8);
	}

	public void settle() {
		if (step == null) {
			steps.settle();
			return;
		}
		// One task at a time, so that nothing runs unseen between two.
		while (steps.worker.step() || steps.main.step()) {
			step.run();
		}
	}

	private Runnable step;

	// Run act after every task of the worker and of the main thread.
	public void onStep(Runnable act) {
		step = act;
	}

	public void write(String path, String text) {
		try {
			Files.write(new File(root, path).toPath(),
					text.getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			throw new AssertionError(e);
		}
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

	// Run path: the messages of its build, errors and warnings.
	public List<String> messages(ProjectPath path) {
		project.runThisFile(path);
		List<String> messages = new ArrayList<>();
		OpenProject.Build[] built = {null};
		project.prepare(BuiltinNames.ALL, build -> built[0] = build);
		settle();
		for (ProjectDiagnostic diagnostic : built[0].preparation().diagnostics()) {
			messages.add(diagnostic.file() + ": " + diagnostic.message());
		}
		return messages;
	}

	// The names of what Share of path sends.
	public List<String> shared(ProjectPath path) {
		List<String> names = new ArrayList<>();
		project.share(BuiltinNames.ALL, path,
				(files, entry) -> OwnNumbers.NONE,
				(sharing, problem) -> names.addAll(sharing.files().keySet()));
		settle();
		return names;
	}

	// As the drawer does once the user agreed to lose what is unsaved.
	public void delete(ProjectPath path) {
		project.delete(path, java.util.Map.of(), moved -> {
			if (moved instanceof OpenProject.Unsaved unsaved) {
				project.delete(path, unsaved.texts(), again -> {
				});
			}
		});
		settle();
		if (has(path.toString())) {
			throw new AssertionError(path + " was not deleted");
		}
	}

	// Every line, in every file, that names path or a file below it.
	public List<HostDirectives.Reference> lines(ProjectPath path) {
		List<HostDirectives.Reference> lines = new ArrayList<>();
		project.readers(path, () -> true, read -> lines.addAll(read.lines()));
		settle();
		return lines;
	}

	public OpenProject.Readers readers(ProjectPath path) {
		OpenProject.Readers[] told = {null};
		project.readers(path, () -> true, read -> told[0] = read);
		settle();
		return told[0];
	}

	public void load(ProjectPath path) {
		project.load(path, ProjectStore.UNKNOWN, problem -> {
		});
		settle();
	}

	public boolean has(String path) {
		return new File(root, path).exists();
	}
}
