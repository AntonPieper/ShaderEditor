package de.markusfisch.android.shadereditor.activity.managers;

import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.widget.PopupMenu;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.navigation.Chosen;
import de.markusfisch.android.shadereditor.navigation.Finding;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.view.MenuFocus;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.ChoosingFoot;
import de.markusfisch.android.shadereditor.widget.FileNameView;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.SheetPage;

/**
 * Chooses shaders, folders and files in the list of all shaders, and does
 * with all of them what the buttons at its foot say. Those that do nothing
 * with what is chosen stand dimmed in their places and say why. A turn keeps what is
 * chosen, the end of the process does not. Main thread only.
 */
final class Choosing implements NavigationAdapter.Choice, SheetContent.Choice {
	interface Host {
		/**
		 * Make whole the wallpaper; button may ask on which screen first,
		 * and taken runs once that is known.
		 */
		void wallpaper(@NonNull View button, @NonNull Projects.Whole whole,
				@NonNull Runnable taken);

		/** Do action, a copy or sharing, with whole. */
		void whole(@NonNull OpenItem.Action action,
				@NonNull Projects.Whole whole);

		/** Choose what to share of folder of key, null for all of it. */
		void shareFolder(@NonNull String key, @Nullable ProjectPath folder);

		/** Share what is at paths of key, called name. */
		void share(@NonNull String key, @NonNull List<ProjectPath> paths,
				@NonNull String name);

		/** Take the folders opened with keys, called name, off the list. */
		void removePlaces(@NonNull List<String> keys, @NonNull String name);

		/** Take the shaders the site knows by ids off the phone. */
		void removeKept(@NonNull List<String> ids);

		/** Whether entry, of somebody else or an example, is open. */
		boolean isOpen(@NonNull Chosen.Entry entry);

		/** Save a copy of what is open as it is in the editor now. */
		void copyOpen(int copies, @Nullable String failed);

		/** Tell message, with Undo where undo is not null. */
		void tell(@NonNull String message, @Nullable Runnable undo);
	}

	/** What a turn keeps. */
	public static final class State extends ViewModel {
		final Chosen chosen = new Chosen();
		boolean on;
		// Where it began: another level ends it.
		Level level;
		// Until each asks or its file goes: the X takes them back, and after
		// a turn the next screen goes on with them.
		private final List<Deletion> going = new ArrayList<>();
	}

	/** A Delete of what is at paths of the folder key, one shown as name. */
	private record Deletion(@NonNull String key,
			@NonNull List<ProjectPath> paths, @NonNull String name,
			int folders) {
	}

	/** What storage says of one of them. */
	private record Can(boolean there, boolean write, boolean move) {
	}

	private static final int WALLPAPER = 0;
	private static final int SHARE = 1;
	private static final int COPY = 2;
	private static final int MOVE = 3;
	private static final int GIT_HUB = 4;
	private static final int HIDE = 5;
	private static final int DELETE = 6;

	private final AppCompatActivity activity;
	private final SheetPage page;
	private final PagePanel panel;
	private final FolderBrowser browser;
	private final ProjectHolds holds;
	private final Projects projects;
	private final FolderActions actions;
	@Nullable
	private final OtherShaders others;
	@Nullable
	private final GitDrawer git;
	private final Host host;
	private final State state;
	private final Chosen chosen;
	private final View top;
	private final FileNameView title;
	private final View rename;
	private final ChoosingFoot foot;
	// By key and path, for what storage was asked about.
	private final Map<String, Can> known = new HashMap<>();
	// What it is being asked about.
	private final Set<String> asking = new HashSet<>();
	// The project of those chosen, held until the choice ends.
	@Nullable
	private OpenProject project;
	// Told of what was asked for before: a later choice does not want it.
	private int asked;
	// What was asked for is fetched.
	private boolean fetching;
	// A Delete has not reached the folder yet.
	private boolean deleting;

	Choosing(@NonNull AppCompatActivity activity, @NonNull PagePanel panel,
			@NonNull FolderBrowser browser, @NonNull ProjectHolds holds,
			@NonNull FolderActions actions, @Nullable OtherShaders others,
			@Nullable GitDrawer git, @NonNull Host host) {
		this.activity = activity;
		this.panel = panel;
		page = panel.view();
		this.browser = browser;
		this.holds = holds;
		projects = holds.projects();
		this.actions = actions;
		this.others = others;
		this.git = git;
		this.host = host;
		state = new ViewModelProvider(activity).get(State.class);
		chosen = state.chosen;
		top = page.findViewById(R.id.choosing_top);
		title = page.findViewById(R.id.choosing_title);
		rename = page.findViewById(R.id.choosing_rename);
		foot = page.findViewById(R.id.choosing_foot);
		page.findViewById(R.id.choosing_end).setOnClickListener(v -> {
			// Only this says that a Delete is not wanted any more.
			actions.cancelDeletion();
			state.going.clear();
			end();
		});
		rename.setOnClickListener(v -> rename());
		for (int i = 0; i < foot.getChildCount(); ++i) {
			int button = i;
			foot.getChildAt(i).setOnClickListener(v -> act(button));
		}
		foot.setTell(why -> host.tell(why.toString(), null));
		browser.setChoice(this);
		panel.strip().setChoice(this);
		if (state.on) {
			show();
		}
		for (Deletion deletion : new ArrayList<>(state.going)) {
			reach(deletion);
		}
	}

	@Override
	public boolean isOn() {
		return state.on;
	}

	/** Begin with none, for who cannot hold one. */
	void begin() {
		if (!state.on) {
			state.on = true;
			state.level = browser.shown(browser.level());
			show();
		}
	}

	/** End it; whether it was on. */
	boolean end() {
		if (!state.on) {
			return false;
		}
		state.on = false;
		chosen.clear();
		known.clear();
		asking.clear();
		++asked;
		deleting = false;
		setFetching(false);
		if (project != null) {
			holds.release(project);
			project = null;
		}
		show();
		return true;
	}

	/** The level shown is another, or the same again. */
	void onGo(@NonNull Level to) {
		if (state.on && !browser.shown(to).equals(state.level)) {
			end();
		}
	}

	/** Files may have gone or changed: what is gone is not chosen. */
	void recheck() {
		if (state.on) {
			known.clear();
			asking.clear();
			ask();
		}
	}

	void destroy() {
		++asked;
		if (project != null) {
			holds.release(project);
			project = null;
		}
	}

	@Override
	public boolean can(@NonNull Row row) {
		return entry(row) != null;
	}

	@Override
	public boolean has(@NonNull Row row) {
		Chosen.Entry entry = entry(row);
		return entry != null && chosen.has(entry);
	}

	@Override
	public void toggle(@NonNull Row row) {
		toggle(entry(row));
	}

	@Override
	public boolean has(@NonNull Projects.Seen seen) {
		return chosen.has(entry(seen));
	}

	// Held at the shader, the list comes, where the others are.
	@Override
	public void toggle(@NonNull Projects.Seen seen) {
		if (!panel.isShown()) {
			panel.open();
		}
		toggle(entry(seen));
	}

	private Chosen.Entry entry(@NonNull Row row) {
		Item.Place place = browser.placeOf(row);
		String key = place.level().key();
		return Chosen.of(row, place, projects.isExamples(key));
	}

	@NonNull
	private Chosen.Entry entry(@NonNull Projects.Seen seen) {
		return Chosen.seen(seen.id(), seen.path().toString(),
				SheetContent.nameOf(seen), seen.site(),
				projects.isExamples(seen.id()));
	}

	private void toggle(@NonNull Chosen.Entry entry) {
		if (fetching) {
			return;
		}
		begin();
		chosen.toggle(entry);
		if (chosen.size() == 0) {
			end();
			return;
		}
		update();
		ask();
	}

	private void show() {
		View header = page.findViewById(R.id.navigation_header);
		if (state.on && header.hasFocus()) {
			browser.list().requestFocus();
			SoftKeyboard.hide(activity, header);
		}
		// It keeps its room, so that the list stays where it is.
		header.setVisibility(state.on ? View.INVISIBLE : View.VISIBLE);
		top.setVisibility(state.on ? View.VISIBLE : View.GONE);
		page.top().setBackgroundColor(!state.on ? 0 : MaterialColors.getColor(
				page, com.google.android.material.R.attr
						.colorSurfaceContainerHigh));
		page.setChoosing(state.on);
		update();
		if (state.on) {
			ask();
		}
	}

	private void update() {
		browser.choiceChanged();
		panel.strip().choiceChanged();
		if (!state.on) {
			return;
		}
		Chosen.Entry one = chosen.one();
		int count = chosen.size();
		String counted = activity.getString(R.string.nav_chosen, count);
		title.setName(count == 0 ? activity.getString(R.string.nav_choose)
				: one != null ? one.name() : counted);
		// The count is heard for one as well.
		title.setContentDescription(one != null
				? counted + ", " + one.name() : null);
		rename.setVisibility(one != null && can(one).write
				? View.VISIBLE : View.GONE);
		boolean places = count > 0;
		boolean kept = count > 0;
		boolean together = chosen.key() != null;
		boolean own = together;
		boolean moves = own;
		boolean foreign = count > 0;
		boolean others = count > 0;
		for (Chosen.Entry entry : chosen.all()) {
			Can can = can(entry);
			places &= entry.isPlace();
			others &= entry.isOther();
			kept &= entry.isOther() && entry.kept();
			own &= can.write;
			moves &= can.move;
			foreign &= isForeign(entry);
		}
		// Not there where it could do nothing: few have a repository.
		foot.getChildAt(GIT_HUB).setVisibility(gitMenu() != null
				? View.VISIBLE : View.GONE);
		foot.getChildAt(HIDE).setVisibility(others && this.others != null
				? View.VISIBLE : View.GONE);
		MaterialButton delete = (MaterialButton) foot.getChildAt(DELETE);
		// What lies elsewhere stays there: it only leaves this app.
		delete.setText(places || kept ? R.string.nav_remove
				: R.string.nav_delete);
		// Why none of them does anything, or 0.
		int all = count == 0 ? R.string.nav_why_none
				: together || places || foreign ? 0 : R.string.nav_why_mixed;
		int change = foreign || places ? R.string.nav_why_own
				: R.string.nav_why_read_only;
		why(WALLPAPER, one != null && one.runs() != null, count == 0 ? all
				: one == null ? R.string.nav_why_one
				: R.string.nav_why_runs);
		why(SHARE, one != null ? !one.isPlace() || one.folder() : together,
				all != 0 ? all : one != null ? R.string.nav_why_open
						: R.string.nav_why_one);
		why(COPY, own || foreign, all != 0 ? all : places
				? R.string.nav_why_open : R.string.nav_why_read_only);
		why(MOVE, moves, all != 0 ? all : own ? R.string.nav_why_stays
				: change);
		why(DELETE, own || places || kept, all != 0 ? all : others
				? R.string.nav_why_not_kept : change);
		if (places || kept) {
			delete.setContentDescription(activity.getString(places
					? R.string.nav_remove_from_list : R.string.about_remove));
		}
	}

	private void why(int button, boolean does, @StringRes int why) {
		foot.setWhy(button, does ? null : activity.getString(why));
	}

	// An example or a shader of somebody else: a copy of it is one's own.
	private boolean isForeign(@NonNull Chosen.Entry entry) {
		return entry.isOther() || projects.isExamples(entry.key());
	}

	@NonNull
	private static String id(@NonNull Chosen.Entry entry) {
		return entry.key() + "\n" + entry.path();
	}

	// Until storage says so, only the library is known to take changes.
	@NonNull
	private Can can(@NonNull Chosen.Entry entry) {
		Can can = known.get(id(entry));
		boolean library = !entry.isPlace() && projects.isLibrary(entry.key());
		return can != null ? can : new Can(true, library,
				library && !isManifest(entry.path()));
	}

	private static boolean isManifest(@NonNull String path) {
		return ProjectPath.of(path).getFileName().equals(
				ProjectManifest.FILE.toString());
	}

	// Asks storage about those not known yet, each folder once.
	private void ask() {
		Map<String, List<Chosen.Entry>> unknown = new HashMap<>();
		for (Chosen.Entry entry : chosen.all()) {
			if (entry.isOther() || entry.isPlace() ||
					known.containsKey(id(entry)) || !asking.add(id(entry))) {
				continue;
			}
			List<Chosen.Entry> of = unknown.get(entry.key());
			if (of == null) {
				of = new ArrayList<>();
				unknown.put(entry.key(), of);
			}
			of.add(entry);
		}
		for (Map.Entry<String, List<Chosen.Entry>> of : unknown.entrySet()) {
			Map<String, Can> told = new HashMap<>();
			projects.change(of.getKey(), store -> {
				Map<String, Set<String>> folders = new HashMap<>();
				for (Chosen.Entry entry : of.getValue()) {
					told.put(id(entry), ask(store, entry.at(), folders));
				}
				return new ProjectStore.Done(null);
			}, done -> {
				if (state.on && !activity.isDestroyed()) {
					known.putAll(told);
					asking.removeAll(told.keySet());
					dropGone(of.getKey(), of.getValue());
				}
			});
		}
	}

	@NonNull
	private static Can ask(@NonNull ProjectStore store,
			@NonNull ProjectPath path,
			@NonNull Map<String, Set<String>> folders) {
		String folder = path.getFolder();
		ProjectPath in = folder.isEmpty() ? null : ProjectPath.of(folder);
		if (!folders.containsKey(folder)) {
			Set<String> names = null;
			if (store.list(in) instanceof ProjectStore.Entries listed) {
				names = new HashSet<>();
				for (ProjectStore.Entry entry : listed.entries()) {
					names.add(entry.name());
				}
			}
			folders.put(folder, names);
		}
		Set<String> names = folders.get(folder);
		boolean write = store.offers(in).create();
		// One that cannot be read now is not gone.
		return new Can(names == null || names.contains(path.getFileName()),
				write, movable(write, path, () -> store.offers(path)));
	}

	// Whether a file of a folder that takes changes can be moved; the
	// manifest stays with its folder. Storage is asked only then.
	static boolean movable(boolean write, @NonNull ProjectPath path,
			@NonNull Supplier<ProjectStore.Offers> offers) {
		return write && !isManifest(path.toString()) && offers.get().move();
	}

	private void dropGone(@NonNull String key,
			@NonNull List<Chosen.Entry> asked) {
		List<String> gone = new ArrayList<>();
		for (Chosen.Entry entry : asked) {
			if (!can(entry).there) {
				gone.add(entry.path());
			}
		}
		chosen.drop(key, gone);
		if (!gone.isEmpty() && chosen.size() == 0) {
			end();
		} else {
			update();
		}
	}

	// A Delete goes on: until it asks or what it deletes goes, what else is
	// tapped does nothing, as that would drop it.
	private boolean waits() {
		return deleting || actions.deletionWaits();
	}

	private void act(int button) {
		if (waits()) {
			return;
		}
		Chosen.Entry one = chosen.one();
		List<Chosen.Entry> all = chosen.all();
		switch (button) {
			case WALLPAPER -> fetch(all, wholes -> host.wallpaper(
					foot.getChildAt(WALLPAPER), wholes.get(0), this::end));
			case SHARE -> {
				if (one == null) {
					List<ProjectPath> paths = chosen.paths();
					String key = chosen.key();
					end();
					host.share(key, paths, actions.name(paths));
				} else if (one.folder()) {
					end();
					host.shareFolder(one.key(), one.isPlace() ? null
							: one.at());
				} else if (isForeign(one)) {
					fetch(all, wholes -> {
						end();
						host.whole(OpenItem.Action.SHARE, wholes.get(0));
					});
				} else {
					end();
					host.share(one.key(), List.of(one.at()), one.name());
				}
			}
			case COPY -> {
				if (!isForeign(all.get(0))) {
					with((key, project) -> {
						List<ProjectPath> paths = chosen.paths();
						actions.saveCopies(key, project, paths);
						end();
					});
					return;
				}
				// What was typed in the one open is only in the editor.
				boolean open = false;
				for (int i = all.size() - 1; i >= 0; --i) {
					if (host.isOpen(all.get(i))) {
						all.remove(i);
						open = true;
					}
				}
				boolean copiesOpen = open;
				fetch(all, wholes -> {
					end();
					// The open one is copied last: its copy opens, and it
					// tells of all, or why there is none.
					if (wholes.isEmpty()) {
						host.copyOpen(0, null);
					} else if (one == null) {
						copy(wholes, 0, 0, null, null, copiesOpen);
					} else {
						host.whole(OpenItem.Action.SAVE_COPY, wholes.get(0));
					}
				});
			}
			case MOVE -> with((key, project) -> {
				List<ProjectPath> paths = chosen.paths();
				actions.move(key, project, paths, in(key, paths.get(0)));
			});
			case GIT_HUB -> {
				PopupMenu menu = gitMenu();
				if (menu != null) {
					Runnable back = MenuFocus.opened(
							foot.getChildAt(GIT_HUB));
					menu.setOnDismissListener(closed -> back.run());
					menu.show();
				}
			}
			case HIDE -> hide(all);
			case DELETE -> delete(one, all);
			default -> {
			}
		}
	}

	// Gone from every list, the search too, once the disk took it; Undo
	// takes back only what this added.
	private void hide(@NonNull List<Chosen.Entry> all) {
		String name = name(all);
		end();
		List<String> added = new ArrayList<>();
		boolean[] taken = {true};
		int[] left = {all.size()};
		for (Chosen.Entry entry : all) {
			Index.Shader shader = others.find(entry.path());
			// Its author may be called otherwise now.
			String id = shader != null ? shader.id() : entry.path();
			others.hide(id, true, (took, changed) -> {
				taken[0] &= took;
				if (changed) {
					added.add(id);
				}
				if (--left[0] > 0 || activity.isDestroyed()) {
					return;
				}
				browser.searchAgain();
				host.tell(activity.getString(taken[0] ? R.string.about_hidden
								: R.string.about_not_hidden, name),
						added.isEmpty() ? null : () -> show(added));
			});
		}
	}

	private void show(@NonNull List<String> hidden) {
		for (String id : hidden) {
			others.hide(id, false, (took, changed) -> {
				if (!activity.isDestroyed()) {
					browser.searchAgain();
				}
			});
		}
	}

	@NonNull
	private String name(@NonNull List<Chosen.Entry> all) {
		return all.size() == 1 ? all.get(0).name()
				: activity.getResources().getQuantityString(
						R.plurals.nav_items, all.size(), all.size());
	}

	private void delete(@Nullable Chosen.Entry one,
			@NonNull List<Chosen.Entry> all) {
		if (chosen.key() == null) {
			List<String> ids = new ArrayList<>();
			for (Chosen.Entry entry : all) {
				ids.add(entry.isOther() ? entry.path() : entry.key());
			}
			boolean others = all.get(0).isOther();
			end();
			if (others) {
				host.removeKept(ids);
			} else {
				host.removePlaces(ids, name(all));
			}
			return;
		}
		// One marked inside a marked folder goes with it.
		List<ProjectPath> paths = chosen.paths();
		String name = one != null ? called(one) : "";
		int folders = 0;
		for (Chosen.Entry entry : all) {
			if (paths.contains(entry.at())) {
				if (entry.folder()) {
					++folders;
				}
				if (paths.size() == 1) {
					name = called(entry);
				}
			}
		}
		var deletion = new Deletion(chosen.key(), paths, name, folders);
		if (goes(deletion)) {
			reach(deletion);
		}
	}

	/** Delete the file at path of project, as its row says. */
	void delete(@NonNull String key, @NonNull OpenProject project,
			@NonNull ProjectPath path) {
		var deletion = new Deletion(key, List.of(path), path.getFileName(), 0);
		if (goes(deletion)) {
			delete(project, deletion);
		}
	}

	// Whether deletion begins: the second tap of one does nothing.
	private boolean goes(@NonNull Deletion deletion) {
		return !state.going.contains(deletion) && state.going.add(deletion);
	}

	private void delete(@NonNull OpenProject project,
			@NonNull Deletion deletion) {
		actions.delete(deletion.key, project, deletion.paths, deletion.name,
				deletion.folders, () -> state.going.remove(deletion));
	}

	// Delete once the folder is there. Back and closing the list end the
	// marking, not this; only the X does.
	private void reach(@NonNull Deletion deletion) {
		// What was asked for before is not wanted any more.
		int choice = ++asked;
		if (project != null && deletion.key.equals(project.id())) {
			delete(project, deletion);
			return;
		}
		if (state.on) {
			// Seen while the folder is opened, and none is marked meanwhile.
			deleting = true;
			setFetching(true);
		}
		holds.look(deletion.key, opened -> {
			OpenProject found = opened.project();
			boolean same = choice == asked;
			if (same) {
				deleted();
			}
			boolean wanted = state.going.contains(deletion) &&
					!activity.isDestroyed();
			if (found != null) {
				if (wanted) {
					delete(found, deletion);
				}
				if (same && state.on) {
					if (project != null) {
						holds.release(project);
					}
					project = found;
				} else {
					holds.release(found);
				}
			} else if (wanted) {
				state.going.remove(deletion);
				if (opened.problem() != null) {
					host.tell(SaidWords.of(activity, opened.problem()), null);
				}
			}
		});
	}

	// The Delete has reached the folder, or never will.
	private void deleted() {
		if (deleting) {
			deleting = false;
			setFetching(false);
		}
	}

	private void rename() {
		Chosen.Entry one = chosen.one();
		if (one == null || waits()) {
			return;
		}
		with((key, project) -> actions.namesBeside(key, one.at(), names -> {
			if (one.equals(chosen.one()) && !activity.isDestroyed()) {
				actions.rename(key, project, one.at(), names,
						one.folder() ? called(one) : null);
			}
		}));
	}

	// A folder may be called as the shader in it: then with its own name.
	@NonNull
	private static String called(@NonNull Chosen.Entry entry) {
		String file = entry.at().getFileName();
		return entry.folder() ? Finding.both(entry.name(), file) : file;
	}

	private interface Action {
		void on(@NonNull String key, @NonNull OpenProject project);
	}

	// Do action with the project of those chosen, unless another choice
	// came meanwhile.
	private void with(@NonNull Action action) {
		String key = chosen.key();
		int ask = ++asked;
		if (key == null) {
			return;
		} else if (project != null && key.equals(project.id())) {
			action.on(key, project);
			return;
		}
		holds.look(key, opened -> {
			OpenProject found = opened.project();
			if (ask != asked || activity.isDestroyed()) {
				if (found != null) {
					holds.release(found);
				}
			} else if (found == null) {
				if (opened.problem() != null) {
					host.tell(SaidWords.of(activity, opened.problem()),
							null);
				}
			} else {
				if (project != null) {
					holds.release(project);
				}
				project = found;
				action.on(key, found);
			}
		});
	}

	// Hand done each of entries as one that can be copied, shared or shown
	// alone. One of somebody else may be loaded first, which is seen.
	private void fetch(@NonNull List<Chosen.Entry> entries,
			@NonNull Consumer<List<Projects.Whole>> done) {
		setFetching(true);
		fetch(entries, 0, new ArrayList<>(), ++asked, done);
	}

	private void fetch(@NonNull List<Chosen.Entry> entries, int i,
			@NonNull List<Projects.Whole> wholes, int ask,
			@NonNull Consumer<List<Projects.Whole>> done) {
		if (ask != asked) {
			return;
		} else if (i == entries.size()) {
			setFetching(false);
			done.accept(wholes);
			return;
		}
		Chosen.Entry entry = entries.get(i);
		if (entry.isOther() && others != null) {
			others.take(entry.path(), (whole, why) -> {
				if (ask != asked) {
					return;
				} else if (whole == null) {
					setFetching(false);
					host.tell(why, null);
					return;
				}
				wholes.add(whole);
				fetch(entries, i + 1, wholes, ask, done);
			});
			return;
		}
		wholes.add(new Projects.Whole(entry.key(), null,
				ProjectPath.of(entry.runs() != null ? entry.runs()
						: entry.path()), entry.name(), null));
		fetch(entries, i + 1, wholes, ask, done);
	}

	private void setFetching(boolean fetching) {
		if (this.fetching != fetching) {
			this.fetching = fetching;
			panel.setReloading(fetching);
		}
	}

	private void copy(@NonNull List<Projects.Whole> wholes, int i, int copies,
			@Nullable String name, @Nullable String failed,
			boolean thenOpen) {
		if (i == wholes.size()) {
			if (thenOpen) {
				host.copyOpen(copies, failed);
			} else {
				actions.copied(copies, name, failed);
			}
			return;
		}
		projects.copy(wholes.get(i), UniformTable.builtins(), made -> {
			boolean there = made.path() != null;
			copy(wholes, i + 1, copies + (there ? 1 : 0), there
					? Kept.of(projects.libraryKey()).called(
							made.path().toString(), null)
					: name, failed != null ||
					made.problem() == null ? failed : activity.getString(
							there ? R.string.library_not_kept
									: R.string.copy_not_saved,
							SaidWords.of(activity, made.problem())), thenOpen);
		});
	}

	@NonNull
	private static Level in(@NonNull String key, @NonNull ProjectPath path) {
		String folder = path.getFolder();
		return folder.isEmpty() ? Level.root(key) : Level.folder(key, folder);
	}

	// What Git offers for the one folder chosen, null where that is none.
	@Nullable
	private PopupMenu gitMenu() {
		Chosen.Entry one = chosen.one();
		if (git == null || one == null || !one.folder() || one.isPlace() ||
				!projects.isLibrary(one.key())) {
			return null;
		}
		PopupMenu popup = new PopupMenu(activity, foot.getChildAt(GIT_HUB),
				Gravity.END);
		Menu menu = popup.getMenu();
		git.addActions(menu, one.path(), in(one.key(), one.at()));
		return menu.size() > 0 ? popup : null;
	}
}
