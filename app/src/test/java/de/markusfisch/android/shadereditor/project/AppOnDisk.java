package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Function;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * The projects of one process of the app, over sessions in a folder, for
 * tests of other packages: what {@link Projects} does with Android's
 * threads, whose tasks run here when asked. The process dies when the
 * test makes another over the same folder.
 */
public final class AppOnDisk {
	public final ProjectSessions sessions;
	public final Executor worker;
	public final Executor main;
	public final Executor network;
	private final Steps steps = new Steps();
	private final Steps.Queue requests = new Steps.Queue();
	private final LiveProjects live;
	private final Function<ProjectSessions.Locator, SafProjects.Opened> files;

	public AppOnDisk(File folder, Function<ProjectSessions.Locator,
			SafProjects.Opened> files) {
		this.files = files;
		sessions = new ProjectSessions(folder);
		worker = steps.worker;
		main = steps.main;
		network = requests;
		live = new LiveProjects(sessions, steps.worker, steps.main,
				steps.timers, OpenProject.MAX_BUDGET);
	}

	/** What is open now. */
	public Set<String> open() {
		return live.ids();
	}

	/** Open a session as the one shown, as Projects.open does. */
	public OpenProject open(String id) {
		OpenProject[] opened = {null};
		live.open(id, files::apply, project -> {
			project.remember();
			opened[0] = project;
		});
		settle();
		return opened[0];
	}

	public void settle() {
		do {
			steps.settle();
		} while (request());
	}

	/** Run the requests alone; nobody has heard of them after it. */
	public boolean request() {
		return requests.run();
	}

	/** The text of the file at path as the editor has it. */
	public String text(OpenProject project, String path) {
		return document(project, path).text().toString();
	}

	/** Type over all of the file at path; the timer that keeps it runs. */
	public void type(OpenProject project, String path, String text) {
		Document document = document(project, path);
		document.replace(0, document.text().length(), Text.of(text));
		steps.later.run();
		settle();
	}

	/** Undo the last step in the file at path; the timer runs. */
	public void undo(OpenProject project, String path) {
		document(project, path).undo();
		steps.later.run();
		settle();
	}

	private Document document(OpenProject project, String path) {
		ProjectPath file = ProjectPath.parse(path).value();
		project.load(file, ProjectStore.UNKNOWN, problem -> {
			if (problem != null) {
				throw new AssertionError(problem);
			}
		});
		settle();
		return project.document(file);
	}

	/** Build what project runs. */
	public Preparation build(OpenProject project) {
		List<OpenProject.Build> builds = new ArrayList<>();
		project.prepare(BuiltinNames.ALL, builds::add);
		settle();
		return builds.get(0).preparation();
	}

	/** The ids listed under Other places. */
	public Collection<String> places() {
		List<String> ids = new ArrayList<>();
		for (ProjectSessions.Recent place : Projects.places(
				sessions.recent(), null, null)) {
			ids.add(place.id());
		}
		return ids;
	}

	/** What a start of the app shows. */
	public Projects.Shown lastShown() {
		return Projects.lastShown(sessions, null, null);
	}
}
