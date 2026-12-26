package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.navigation.Moves;
import de.markusfisch.android.shadereditor.opengl.Keep;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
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
		// The one drawn last at the end; their projects may be closed.
		private final List<Picture> pictures = new ArrayList<>();
		// Of files deleted since the last offer: what they kept goes where
		// Undo finds it, also what the engine draws until it hears.
		private final List<Picture> deleted = new ArrayList<>();
		private final long mostBytes;
		// What can be undone, held while its message is told:
		// a screen made again tells it anew.
		private Offer offer;
		// Tells it on the screen there is now.
		private Runnable teller = () -> {
		};
		private boolean cleared;
		// By project id: the actions that change several of its files, and
		// what waits for the last of them to end.
		private final Map<String, Integer> changing = new HashMap<>();
		private final Map<String, Runnable> still = new HashMap<>();

		// What was drawn holds its files, images too: together at most
		// mostBytes, see trim().
		public Shared(@NonNull Projects projects, long mostBytes) {
			this.projects = projects;
			this.mostBytes = mostBytes;
		}

		/**
		 * No screen follows: what was left open for it closes, and what is
		 * still held once it is let go.
		 */
		public void clear() {
			cleared = true;
			if (offer != null) {
				offer.letGo();
				--held.get(offer.project()).count;
				offer = null;
			}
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

	/**
	 * What a file that runs shows, the same object for as long as it is
	 * that file: a rename or move takes it along, and a file made under
	 * the name of a deleted one has another.
	 */
	public static final class Picture implements Keep.Holder {
		private final String project;
		// What keeps is written on another thread.
		private volatile ProjectPath path;
		// Whether its file was deleted, and not yet where to.
		private volatile boolean gone;
		private final Keep keep;
		private ShaderEngine.Drawn drawn;

		private Picture(@NonNull Projects projects, @NonNull String project,
				@NonNull ProjectPath path) {
			this.project = project;
			this.path = path;
			keep = new Keep(new Keep.Storage() {
				@NonNull
				@Override
				public KeptStore.Kept read() throws IOException {
					return store().read(Picture.this.path);
				}

				@Override
				public byte[] bytes(@NonNull KeptStore.Value value) {
					var store = projects.kept(project);
					return store != null
							? store.bytes(Picture.this.path, value) : null;
				}

				@Override
				public Map<String, KeptStore.Value> write(
						@NonNull Map<String, KeptStore.Value> values,
						@NonNull KeptStore.Bytes bytes) throws IOException {
					return gone ? null : store().write(Picture.this.path,
							values, bytes);
				}

				@Override
				public void setAside() throws IOException {
					if (!gone) {
						store().setAside(Picture.this.path);
					}
				}

				@Override
				public void followed(@NonNull ProjectPath from,
						@NonNull ProjectPath to) {
					var store = projects.kept(project);
					if (store != null) {
						store.followed(from, to);
					}
				}

				@NonNull
				private KeptStore store() throws IOException {
					var store = projects.kept(project);
					if (store == null) {
						throw new IOException("the folder is gone");
					}
					return store;
				}
			});
		}

		@NonNull
		@Override
		public Keep keep() {
			return keep;
		}

		// What the engine drew last of it before something else ran: that is
		// drawn when it runs again, also on the screen made again, and its
		// texts do not build.
		@Nullable
		public ShaderEngine.Drawn drawn() {
			return drawn;
		}
	}

	/**
	 * What one deletion took in project, of key, in that order, or what was
	 * moved there, see MovingFiles.undo, which said offers to undo.
	 */
	record Offer(@NonNull String key, @NonNull OpenProject project,
			@NonNull List<OpenProject.Undo> undos,
			@Nullable Document.Link moves, @NonNull String said) {
		Offer(@NonNull String key, @NonNull OpenProject project,
				@NonNull List<OpenProject.Undo> undos, @NonNull String said) {
			this(key, project, undos, null, said);
		}

		// Nobody undoes it anymore.
		private void letGo() {
			for (OpenProject.Undo undo : undos) {
				project.letGo(undo);
			}
		}
	}

	// What the screen keeps of a project while it is open.
	private static final class Held {
		private int count;
		// The last of its events the pictures followed.
		private int heard;
		private final WayBack wayBack = new WayBack();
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
	public void look(@NonNull String id,
			@NonNull FileTexts.Callback<Projects.Opened> done) {
		if (!ended) {
			projects().look(id, opened -> done.done(hold(opened)));
		}
	}

	// The project of id while it is open here, also as the screen before
	// left it, or null.
	@Nullable
	OpenProject held(@NonNull String id) {
		for (OpenProject project : shared.held.keySet()) {
			if (project.id().equals(id)) {
				return project;
			}
		}
		return null;
	}

	@Nullable
	Offer offered() {
		return shared.offer;
	}

	// Run teller now and once there is another offer.
	void onOffer(@NonNull Runnable teller) {
		shared.teller = teller;
		teller.run();
	}

	// In place of the one before, which ends.
	void offer(@NonNull Offer offer) {
		if (shared.cleared) {
			// Nobody is left to undo it.
			offer.letGo();
			return;
		}
		hold(offer.project());
		if (shared.offer != null) {
			end(shared.offer);
		}
		shared.offer = offer;
		followUndos(offer);
		shared.teller.run();
	}

	// What was deleted is kept under another name until its Undo ends, and
	// what its shaders keep is with it.
	private void followUndos(@NonNull Offer offer) {
		followMoves(offer.project());
		for (Picture picture : shared.deleted) {
			for (OpenProject.Undo undo : offer.undos()) {
				String path = picture.path.toString();
				String from = undo.path().toString();
				if (picture.project.equals(offer.project().id()) &&
						Moves.within(path, from)) {
					picture.path = ProjectPath.parse(Moves.renamed(path, from,
							undo.aside().toString())).value();
					picture.gone = false;
					picture.keep.renamed(undo.path(), undo.aside());
					break;
				}
			}
		}
		shared.deleted.clear();
	}

	void end(@NonNull Offer offer) {
		if (take(offer)) {
			offer.letGo();
			release(offer.project());
		}
	}

	// Whether it still stood: who takes it to undo it releases its project.
	boolean take(@NonNull Offer offer) {
		boolean stood = shared.offer == offer;
		shared.offer = stood ? null : shared.offer;
		return stood;
	}

	// An action on several files of the project of id begins: they change
	// one after the other, until still.
	void changing(@NonNull String id) {
		Integer actions = shared.changing.get(id);
		shared.changing.put(id, actions == null ? 1 : actions + 1);
	}

	void still(@NonNull String id) {
		int actions = shared.changing.get(id) - 1;
		if (actions > 0) {
			shared.changing.put(id, actions);
			return;
		}
		shared.changing.remove(id);
		Runnable then = shared.still.remove(id);
		if (then != null) {
			then.run();
		}
	}

	// Run then, which reads all of the project of id, when no action
	// changes it: at once, or once after the last, in place of what was
	// asked before. After each file instead, the reads would pile up.
	void whenStill(@NonNull String id, @NonNull Runnable then) {
		if (shared.changing.containsKey(id)) {
			shared.still.put(id, then);
		} else {
			then.run();
		}
	}

	// Opened elsewhere, such as through the picker.
	public void hold(@NonNull OpenProject project) {
		Held held = shared.held.get(project);
		if (held == null) {
			held = new Held();
			for (OpenProject.Event event : project.events(0)) {
				held.heard = event.number();
			}
			shared.held.put(project, held);
		}
		++held.count;
	}

	// Closed when none hold it; what a screen that ended lets go stays open
	// for the one made again, as long as one may be.
	public void release(@NonNull OpenProject project) {
		followMoves(project);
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

	// Of the file at path in a held project.
	@NonNull
	public Picture picture(@NonNull OpenProject project,
			@NonNull ProjectPath path) {
		followMoves(project);
		for (Picture picture : shared.pictures) {
			if (picture.project.equals(project.id()) &&
					picture.path.equals(path)) {
				return picture;
			}
		}
		Picture picture = new Picture(shared.projects, project.id(), path);
		shared.pictures.add(picture);
		return picture;
	}

	// Unless its file was deleted.
	public void keepDrawn(@NonNull Picture picture,
			@NonNull ShaderEngine.Drawn drawn) {
		if (!shared.pictures.remove(picture)) {
			return;
		}
		shared.pictures.add(picture);
		picture.drawn = drawn;
	}

	// Lets go what was drawn longest ago beyond the bound, but never the
	// last, nor of running, which does not count: the engine has its files.
	// Not before it is known what runs, else that is what may go.
	public void trim(@Nullable Picture running) {
		long bytes = 0;
		boolean last = true;
		for (int i = shared.pictures.size() - 1; i >= 0; --i) {
			Picture picture = shared.pictures.get(i);
			if (picture == running || picture.drawn == null) {
				continue;
			}
			bytes += picture.drawn.bytes();
			if (!last && bytes > shared.mostBytes) {
				picture.drawn = null;
			}
			last = false;
		}
	}

	// All renames and deletions the app makes are events of a project held
	// meanwhile: they are followed before a path is looked up and before the
	// project may close.
	private void followMoves(@NonNull OpenProject project) {
		Held held = shared.held.get(project);
		if (held == null) {
			return;
		}
		for (OpenProject.Event event : project.events(held.heard)) {
			// Some were missed: whose picture is whose is not known anymore.
			boolean missed = event.number() > held.heard + 1;
			held.heard = event.number();
			for (Iterator<Picture> it = shared.pictures.iterator();
					it.hasNext(); ) {
				Picture picture = it.next();
				if (picture.project.equals(project.id()) &&
						(missed || !follows(picture, event.change()))) {
					it.remove();
					picture.gone = true;
					shared.deleted.add(picture);
				}
			}
		}
	}

	// False when its file is gone.
	private static boolean follows(@NonNull Picture picture,
			@NonNull OpenProject.Moved change) {
		String path = picture.path.toString();
		if (change instanceof OpenProject.Renamed renamed) {
			String from = renamed.from().toString();
			String to = renamed.to().toString();
			if (!Moves.within(path, from)) {
				// What was there went without the app.
				picture.gone = Moves.within(path, to);
			} else {
				picture.path = ProjectPath.parse(
						Moves.renamed(path, from, to)).value();
			}
			// Also of a pass it reads.
			picture.keep.renamed(renamed.from(), renamed.to());
		} else if (change instanceof OpenProject.Deleted deleted) {
			picture.gone = Moves.within(path, deleted.path().toString());
		}
		return !picture.gone;
	}

	// The screen is destroyed, before its parts let go what they hold.
	public void end() {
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
