package de.markusfisch.android.shadereditor.activity.managers;

import android.content.pm.PackageManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.util.Consumer;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.project.Projects;

/**
 * What can be done with the file that is open, for the sheet of the bar:
 * only what is offered now, and what each entry stands at.
 */
public final class OpenShader implements SheetContent.Subject {
	/** The entries that the activity does. */
	public interface Actions {
		void copy();

		void delete();

		void wallpaper();

		/** Whether the system shows it now. */
		boolean isWallpaper();

		void find();

		void goTo();

		void add();

		/** Run what shows something over the code, or in it. */
		void overCode(@NonNull Runnable shows);

		boolean canFind();

		boolean canGoTo();
	}

	private static final int MOST_SEEN = 12;

	private final AppCompatActivity activity;
	private final LibraryScreen screen;
	private final NavigationDrawer drawer;
	private final Projects projects;
	private final ShaderViewManager shaderViewManager;
	private final Runnable showPasses;
	private final Runnable showAll;
	private final Actions actions;
	private final MoreShaders more;

	OpenShader(@NonNull AppCompatActivity activity,
			@NonNull LibraryScreen screen, @NonNull NavigationDrawer drawer,
			@NonNull Projects projects,
			@NonNull ShaderViewManager shaderViewManager,
			@NonNull Runnable showPasses, @NonNull Runnable showAll,
			@NonNull Actions actions) {
		this.activity = activity;
		this.screen = screen;
		this.drawer = drawer;
		this.projects = projects;
		this.shaderViewManager = shaderViewManager;
		this.showPasses = showPasses;
		this.showAll = showAll;
		this.actions = actions;
		more = new MoreShaders(activity, projects, drawer, showAll);
	}

	@Nullable
	private ProjectFile file() {
		return screen.open() instanceof ProjectFile file ? file : null;
	}

	@NonNull
	private String key(@NonNull ProjectFile file) {
		return file.getProject().id();
	}

	// A main file is called as its folder already.
	@Nullable
	@Override
	public String folder() {
		String folder = in();
		return folder != null && folder.equals(file().called(file().getPath()))
				? activity.getString(R.string.sheet_files)
				: folder;
	}

	@Nullable
	private String in() {
		ProjectFile file = file();
		if (file == null || file.isSingle()) {
			return null;
		}
		String folder = file.getPath().getFolder();
		if (!folder.isEmpty()) {
			return folder.substring(folder.lastIndexOf('/') + 1);
		}
		String name = file.getProject().name();
		return name != null && !projects.isLibrary(key(file))
				? name
				: activity.getString(R.string.shaders);
	}

	@Override
	public void showFolder() {
		ProjectFile file = file();
		if (file != null) {
			actions.overCode(() ->
					drawer.showFolderOf(key(file), file.getPath()));
		}
	}

	@Nullable
	@Override
	public Act wallpaper() {
		if (!offers(OpenItem.Action.WALLPAPER) ||
				!activity.getPackageManager().hasSystemFeature(
						PackageManager.FEATURE_LIVE_WALLPAPER)) {
			return null;
		}
		String from = screen.wallpaperFrom();
		boolean update = actions.isWallpaper();
		return new Act(from == null
				? activity.getString(update
						? R.string.update_wallpaper
						: R.string.set_as_wallpaper)
				: activity.getString(update
						? R.string.update_wallpaper_from
						: R.string.set_file_as_wallpaper, from),
				R.drawable.ic_wallpaper, actions::wallpaper);
	}

	// The button says one word: what it takes, or that it renews what is
	// there, is said under it.
	@Nullable
	@Override
	public CharSequence wallpaperOf() {
		Act act = wallpaper();
		return act != null && (screen.wallpaperFrom() != null ||
				actions.isWallpaper()) ? act.title() : null;
	}

	@Nullable
	@Override
	public Act share() {
		return offers(OpenItem.Action.SHARE)
				? new Act(activity.getString(R.string.share_shader),
						R.drawable.ic_share, () -> screen.open().share())
				: null;
	}

	private boolean offers(@NonNull OpenItem.Action action) {
		return screen.open().hasText() && screen.open().offers(action);
	}

	@NonNull
	@Override
	public List<List<Act>> acts() {
		List<List<Act>> groups = new ArrayList<>();
		add(groups, theFile());
		add(groups, theText());
		add(groups, thePicture());
		if (offers(OpenItem.Action.DELETE)) {
			add(groups, List.of(new Act(activity.getString(
					R.string.nav_delete), R.drawable.ic_delete, null, true,
					actions::delete)));
		}
		return groups;
	}

	private static void add(@NonNull List<List<Act>> groups,
			@NonNull List<Act> group) {
		if (!group.isEmpty()) {
			groups.add(group);
		}
	}

	@NonNull
	private List<Act> theFile() {
		List<Act> acts = new ArrayList<>();
		ProjectFile file = file();
		// As the drawer's menu of the same file: where it can be deleted
		// its folder can be changed.
		boolean own = file != null && offers(OpenItem.Action.DELETE);
		if (own) {
			acts.add(new Act(activity.getString(R.string.nav_rename),
					R.drawable.ic_edit,
					() -> drawer.rename(key(file), file.getProject(),
							file.getPath())));
		}
		if (offers(OpenItem.Action.SAVE_COPY)) {
			acts.add(new Act(activity.getString(R.string.duplicate_shader),
					R.drawable.ic_content_copy, actions::copy));
		}
		if (own) {
			acts.add(new Act(activity.getString(R.string.nav_move),
					R.drawable.ic_file_move, in(), false,
					() -> drawer.move(key(file), file.getProject(),
							file.getPath())));
		}
		if (offers(OpenItem.Action.RUN_THIS_FILE)) {
			acts.add(new Act(activity.getString(R.string.nav_run_this_file),
					R.drawable.ic_play_arrow,
					() -> screen.open().runThisFile()));
		}
		return acts;
	}

	// The row of tools has them too, but only while one types, and in
	// landscape not even then where the keyboard leaves it no room.
	@NonNull
	private List<Act> theText() {
		List<Act> acts = new ArrayList<>();
		if (actions.canFind()) {
			acts.add(new Act(activity.getString(R.string.find),
					R.drawable.ic_search,
					() -> actions.overCode(actions::find)));
		}
		if (actions.canGoTo()) {
			acts.add(new Act(activity.getString(R.string.go_to),
					R.drawable.ic_list,
					() -> actions.overCode(actions::goTo)));
			acts.add(new Act(activity.getString(R.string.add_uniform),
					R.drawable.ic_add,
					() -> actions.overCode(actions::add)));
		}
		return acts;
	}

	@NonNull
	private List<Act> thePicture() {
		List<Act> acts = new ArrayList<>();
		if (screen.open().hasText()) {
			acts.add(new Act(activity.getString(R.string.resolution),
					R.drawable.ic_tune, shaderViewManager.passesOrQuality(),
					false, () -> actions.overCode(showPasses)));
		}
		StateActions states = screen.states();
		if (states.canSave()) {
			acts.add(new Act(activity.getString(R.string.state_save),
					R.drawable.ic_bookmark, states::save));
		}
		if (states.canOpen()) {
			acts.add(new Act(activity.getString(R.string.state_open),
					R.drawable.ic_history, states::open));
		}
		String about = screen.aboutName();
		if (about != null) {
			acts.add(new Act(activity.getString(R.string.about_shader, about),
					R.drawable.ic_info, licence(), false, screen::about));
		}
		return acts;
	}

	@Nullable
	private String licence() {
		String id = screen.aboutOpen();
		Index.Shader shader = id != null && drawer.others() != null
				? drawer.others().find(id)
				: null;
		return shader == null || shader.licence().isEmpty() ||
				shader.licence().equals("other") ? null : shader.licence();
	}

	@Override
	public void opens(@NonNull Runnable changed) {
		screen.states().look(changed);
	}

	@Override
	public void lastOpened(@NonNull Consumer<List<Projects.Seen>> opened) {
		projects.lastOpened(all -> {
			ProjectFile file = file();
			List<Projects.Seen> others = new ArrayList<>();
			for (Projects.Seen seen : all) {
				if (others.size() < MOST_SEEN && (file == null ||
						!seen.path().equals(file.getPath()) ||
						!seen.id().equals(key(file)))) {
					others.add(seen);
				}
			}
			opened.accept(others);
		});
	}

	@Override
	public void open(@NonNull Projects.Seen seen) {
		drawer.openFile(seen.id(), seen.path(), null);
	}

	@Override
	public void more(@NonNull List<Projects.Seen> seen,
			@NonNull Consumer<List<SheetMore.Section>> told) {
		more.read(file(), seen, told);
	}

	@Override
	public void showAll() {
		showAll.run();
	}
}
