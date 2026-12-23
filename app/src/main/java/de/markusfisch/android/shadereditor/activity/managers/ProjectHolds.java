package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Projects;

/**
 * The projects a screen has open, which the editor and the drawer share:
 * one is closed once neither holds it anymore, so looking into another
 * folder does not close the project of the file in the editor. Whoever
 * holds one lets it go, also after the screen or its model is gone: a move
 * still changes the lines that name the file. Each screen has its own,
 * over what its model shares. Main thread only.
 */
public final class ProjectHolds {
	/**
	 * What the screens of one model hold, one made again after the other.
	 */
	public static final class Shared {
		@NonNull
		private final Projects projects;
		private final Map<OpenProject, Held> held = new IdentityHashMap<>();
		private boolean cleared;

		public Shared(@NonNull Projects projects) {
			this.projects = projects;
		}

		/**
		 * No screen follows: what was left open for it closes, and what is
		 * still held once it is let go.
		 */
		public void clear() {
			cleared = true;
			for (Iterator<Map.Entry<OpenProject, Held>> it =
					held.entrySet().iterator(); it.hasNext(); ) {
				Map.Entry<OpenProject, Held> entry = it.next();
				if (entry.getValue().count == 0) {
					entry.getKey().close();
					it.remove();
				}
			}
		}
	}

	// What the screen keeps of a project while it is open.
	private static final class Held {
		private int count;
		private final WayBack wayBack = new WayBack();
		private Object drawn;
	}

	@NonNull
	private final Shared shared;
	private boolean ended;

	public ProjectHolds(@NonNull Shared shared) {
		this.shared = shared;
	}

	@NonNull
	public Projects projects() {
		return shared.projects;
	}

	// See Projects.look. A screen that ended opens nothing more: nobody
	// there would let it go.
	void look(@NonNull String id,
			@NonNull FileTexts.Callback<Projects.Opened> done) {
		if (!ended) {
			projects().look(id, opened -> done.done(hold(opened)));
		}
	}

	// See Projects.open, and look.
	void open(@NonNull String id,
			@NonNull FileTexts.Callback<Projects.Opened> done) {
		if (!ended) {
			projects().open(id, opened -> done.done(hold(opened)));
		}
	}

	// Opened elsewhere, such as through the picker.
	void hold(@NonNull OpenProject project) {
		Held held = shared.held.get(project);
		if (held == null) {
			held = new Held();
			shared.held.put(project, held);
		}
		++held.count;
	}

	// Closed when none hold it; what a screen that ended lets go stays open
	// for the one made again, as long as one may be.
	void release(@NonNull OpenProject project) {
		Held held = shared.held.get(project);
		if (held == null || held.count == 0 || --held.count > 0 ||
				ended && !shared.cleared) {
			return;
		}
		shared.held.remove(project);
		project.close();
	}

	// The way back of jumps between the files of a held project.
	@NonNull
	WayBack wayBack(@NonNull OpenProject project) {
		Held held = shared.held.get(project);
		return held != null ? held.wayBack : new WayBack();
	}

	// The ways back outlive owner, which goes with its screen.
	void releaseWaysBack(@NonNull Object owner) {
		for (Held held : shared.held.values()) {
			held.wayBack.release(owner);
		}
	}

	// What the engine drew last of what a held project runs, while no
	// screen shows it: the engine of the screen made again draws it when
	// the texts as they are now do not build. Forgotten once taken.
	void setDrawn(@NonNull OpenProject project, @Nullable Object drawn) {
		Held held = shared.held.get(project);
		if (held != null) {
			held.drawn = drawn;
		}
	}

	@Nullable
	Object takeDrawn(@NonNull OpenProject project) {
		Held held = shared.held.get(project);
		if (held == null) {
			return null;
		}
		Object drawn = held.drawn;
		held.drawn = null;
		return drawn;
	}

	// The screen is destroyed, before its parts let go what they hold.
	void end() {
		ended = true;
	}

	@NonNull
	private Projects.Opened hold(@NonNull Projects.Opened opened) {
		if (opened.project() != null) {
			hold(opened.project());
		}
		return opened;
	}
}
