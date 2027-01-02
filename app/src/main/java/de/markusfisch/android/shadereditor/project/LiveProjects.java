package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.project.ProjectSessions.Locator;

/**
 * The projects open in the process, one per session: opening a session
 * that is open gives the same project until it is closed. A session
 * whose files cannot be reached opens with its unsaved text all the
 * same. The registry belongs to the main thread and holds no lock: a
 * project is opened by a task of the worker its storage work runs on,
 * so opening comes after what a project of the session that closed
 * still writes, and is handed over on main. Nothing here waits.
 */
final class LiveProjects {
	interface Opener {
		SafProjects.Opened open(Locator locator);

		default FileTexts.Kept kept(String id, Locator locator) {
			return null;
		}

		// On the worker.
		default VersionKeeper versions(String id) {
			return null;
		}
	}

	private final Map<String, OpenProject> live = new HashMap<>();
	// The callbacks of the sessions being opened, which later calls join.
	private final Map<String, List<FileTexts.Callback<OpenProject>>>
			opening = new HashMap<>();
	private final ProjectSessions sessions;
	private final Executor worker;
	private final Executor main;
	private final OpenProject.Later later;
	private final long budget;

	LiveProjects(ProjectSessions sessions, Executor worker, Executor main,
			OpenProject.Later later, long budget) {
		this.sessions = sessions;
		this.worker = worker;
		this.main = main;
		this.later = later;
		this.budget = budget;
	}

	// Opened through opener on the worker when it is not open. Call it on
	// main; done gets null when there is no such session or opening failed.
	void open(String id, Opener opener, FileTexts.Callback<OpenProject> done) {
		OpenProject project = live.get(id);
		if (project != null) {
			main.execute(() -> {
				// Closed meanwhile: open it again.
				if (live.get(id) == project) {
					done.done(project);
				} else {
					open(id, opener, done);
				}
			});
			return;
		}
		List<FileTexts.Callback<OpenProject>> joined = opening.get(id);
		if (joined != null) {
			joined.add(done);
			return;
		}
		joined = new ArrayList<>();
		joined.add(done);
		opening.put(id, joined);
		worker.execute(() -> {
			OpenProject[] opened = {null};
			try {
				opened[0] = Room.orElse(() -> open(id, opener), null);
			} finally {
				main.execute(() -> publish(id, opener, opened[0]));
			}
		});
	}

	// On the worker; reads storage and touches nothing of the registry.
	private OpenProject open(String id, Opener opener) {
		Locator locator = sessions.locator(id);
		if (locator == null) {
			return null;
		}
		SafProjects.Opened opened = opener.open(locator);
		OpenProject project = OpenProject.open(id, opened.files(), opened.file(),
				opened.problem() != null
						? opened.problem()
						: Said.of(Said.Kind.CANNOT_OPEN),
				sessions, worker, main, later, budget,
				opener.kept(id, locator));
		if (project != null) {
			project.versions = opener.versions(id);
		}
		return project;
	}

	// Sends what every open one holds to the worker now. On main.
	void persist() {
		for (OpenProject project : live.values()) {
			project.persist();
		}
	}

	// What is open or being opened. On main.
	Set<String> ids() {
		Set<String> ids = new HashSet<>(live.keySet());
		ids.addAll(opening.keySet());
		return ids;
	}

	private void publish(String id, Opener opener, OpenProject project) {
		List<FileTexts.Callback<OpenProject>> joined = opening.remove(id);
		if (project != null) {
			live.put(id, project);
			project.onClose(() -> {
				if (live.get(id) == project) {
					live.remove(id);
				}
			});
		}
		for (FileTexts.Callback<OpenProject> done : joined) {
			// One told before may have closed it: nobody is handed a closed project
			// as the one they opened.
			if (project != null && live.get(id) != project) {
				open(id, opener, done);
			} else {
				done.done(project);
			}
		}
	}
}
