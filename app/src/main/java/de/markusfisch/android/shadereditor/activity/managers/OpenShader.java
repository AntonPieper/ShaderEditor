package de.markusfisch.android.shadereditor.activity.managers;

import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.util.TypedValue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.util.Consumer;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.navigation.Description;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;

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

		boolean isSheetOpen();

		/** Close the sheet of the bar. */
		void closeSheet();

		/** Put the caret at the start of line, from 1, of the file. */
		void goToLine(int line);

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
	private final Actions actions;
	private final Describing describing;
	// Whose sentence of the list was asked for.
	@Nullable
	private String listed;

	OpenShader(@NonNull AppCompatActivity activity,
			@NonNull LibraryScreen screen, @NonNull NavigationDrawer drawer,
			@NonNull Projects projects,
			@NonNull ShaderViewManager shaderViewManager,
			@NonNull Runnable showPasses, @NonNull Actions actions,
			@NonNull Describing describing) {
		this.activity = activity;
		this.screen = screen;
		this.drawer = drawer;
		this.projects = projects;
		this.shaderViewManager = shaderViewManager;
		this.showPasses = showPasses;
		this.actions = actions;
		this.describing = describing;
		describing.setActions(actions);
	}

	@Nullable
	@Override
	public Description about() {
		return describing.about();
	}

	@Nullable
	@Override
	public CommunityShaders.Origin origin() {
		return describing.origin();
	}

	// As a link to it does, which says why where it cannot be had.
	@Override
	public void openOrigin() {
		CommunityShaders.Origin origin = origin();
		if (origin != null) {
			drawer.openLinked(origin.id(), () -> {
			});
		}
	}

	@Override
	public boolean canDescribe() {
		return describing.canDescribe() && screen.open().hasText();
	}

	@Override
	public void write(@NonNull String title) {
		describing.change(title);
	}

	@Override
	public void describe(@NonNull Runnable changed) {
		describing.read(changed);
		// The list of Community may say what its file does not.
		String id = screen.aboutOpen();
		if (id != null && !screen.isExampleOpen() && !id.equals(listed)) {
			listed = id;
			drawer.about().look(id, false, () -> describing.read(changed));
		}
	}

	@Override
	public void showAbout(@NonNull String title) {
		describing.show(title);
	}

	@Nullable
	private ProjectFile file() {
		return screen.open() instanceof ProjectFile file ? file : null;
	}

	@NonNull
	private String key(@NonNull ProjectFile file) {
		return file.getProject().id();
	}

	@Nullable
	@Override
	public Object id() {
		ProjectFile file = file();
		return file != null ? List.of(key(file), file.getPath()) : null;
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
		String folder = HalfUpdate.place(file.getPath()).getFolder();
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
		return new Act(activity.getString(from == null
				? word(R.string.update_lock_screen, R.string.update_wallpaper,
						R.string.set_as_wallpaper)
				: word(R.string.update_lock_screen_from,
						R.string.update_wallpaper_from,
						R.string.set_file_as_wallpaper), from),
				R.drawable.ic_wallpaper, actions::wallpaper);
	}

	// One of the three: what runs is on the lock screen alone, at home, or
	// neither.
	private int word(int onLock, int atHome, int neither) {
		ProjectPath running = screen.runningOfLibrary();
		Shown shown = screen.shown();
		if (running == null) {
			return file() == null && actions.isWallpaper() ? atHome : neither;
		}
		return running.equals(shown.onlyLocked()) ? onLock
				: running.equals(shown.home()) ? atHome : neither;
	}

	@NonNull
	@Override
	public CharSequence wallpaperWord() {
		CharSequence word = activity.getText(word(R.string.update_lock_screen,
				R.string.update_wallpaper, R.string.wallpaper));
		if (file() == null ||
				screen.shown().on(screen.runningOfLibrary()) != null) {
			return word;
		}
		// It asks for which screen.
		Drawable arrow = Objects.requireNonNull(AppCompatResources.getDrawable(
				activity, R.drawable.ic_arrow_drop_down)).mutate();
		// As large as the text grows, in the middle of its line and no higher.
		float sp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f,
				activity.getResources().getDisplayMetrics());
		arrow.setBounds(Math.round(-4 * sp), Math.round(-2 * sp),
				Math.round(12 * sp), Math.round(14 * sp));
		arrow.setTint(MaterialColors.getColor(activity,
				com.google.android.material.R.attr.colorOnSurface, 0));
		return new SpannableStringBuilder(word).append('\u00a0').append(
				"\u00a0", new ImageSpan(arrow),
				Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
	}

	@NonNull
	private List<Act> theLockScreen() {
		ProjectPath running = screen.runningOfLibrary();
		if (file() == null || wallpaper() == null || running != null &&
				running.equals(screen.shown().lock())) {
			return List.of();
		}
		String from = screen.wallpaperFrom();
		return List.of(new Act(activity.getString(from == null
				? R.string.use_on_lock_screen
				: R.string.use_file_on_lock_screen, from),
				R.drawable.ic_wallpaper, screen::useOnLockScreen));
	}

	// The button says that it renews what is there: under it stands only
	// which file it takes, where that is not the open one.
	@Nullable
	@Override
	public CharSequence wallpaperOf() {
		Act act = wallpaper();
		return act != null && screen.wallpaperFrom() != null
				? act.title() : null;
	}

	@Nullable
	@Override
	public CharSequence howItRan() {
		return screen.howItRan();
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
		add(groups, theErrors());
		add(groups, theFile());
		add(groups, theLockScreen());
		add(groups, theText());
		add(groups, thePicture());
		ProjectFile file = file();
		String id = screen.aboutOpen();
		if (id != null && file != null) {
			for (List<Act> group : drawer.about().acts(id,
					screen.isExampleOpen(), file.getProject().version())) {
				add(groups, group);
			}
		}
		if (offers(OpenItem.Action.DELETE)) {
			add(groups, List.of(Act.delete(activity, actions::delete)));
		}
		return groups;
	}

	private static void add(@NonNull List<List<Act>> groups,
			@NonNull List<Act> group) {
		if (!group.isEmpty()) {
			groups.add(group);
		}
	}

	// Where the bar's state place has the page's switch, it cannot take
	// to the errors: the sheet does.
	@NonNull
	private List<Act> theErrors() {
		ProjectFile file = file();
		int errors = file != null && screen.hasPage()
				? ProjectDiagnostic.errorCount(
						file.getProject().diagnostics())
				: 0;
		return errors > 0
				? List.of(new Act(activity.getResources().getQuantityString(
						R.plurals.full_screen_errors, errors, errors),
						R.drawable.ic_error, () -> actions.overCode(
								screen::showErrorList)))
				: List.of();
	}

	@NonNull
	private List<Act> theFile() {
		List<Act> acts = new ArrayList<>();
		ProjectFile file = file();
		// As the drawer's menu of the same file: where it can be deleted
		// its folder can be changed.
		boolean own = file != null && offers(OpenItem.Action.DELETE);
		if (own) {
			acts.add(Act.rename(activity, () -> drawer.rename(key(file),
					file.getProject(), file.getPath())));
		}
		// Read-only and unsaved-at-risk files go to the library; an own
		// one is copied beside itself.
		if (offers(OpenItem.Action.SAVE_COPY)) {
			acts.add(Act.saveCopy(activity, actions::copy));
		} else if (own) {
			acts.add(Act.saveCopy(activity, () -> drawer.saveCopy(key(file),
					file.getProject(), file.getPath())));
		}
		// Not by what was read of it: a row that comes and goes would have
		// all of the list made again at every file.
		if (describing.offersDescribing() && file != null) {
			acts.add(new Act(activity.getString(!describing.wasDescribed()
					? R.string.describe : R.string.description_change),
					R.drawable.ic_edit, () -> describing.change(
							file.getPath().getFileName())));
		}
		if (own) {
			acts.add(Act.move(activity, in(), () -> drawer.move(key(file),
					file.getProject(), file.getPath())));
		}
		if (offers(OpenItem.Action.RUN_THIS_FILE)) {
			acts.add(Act.runThisFile(activity,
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
			acts.add(Act.goTo(activity,
					() -> actions.overCode(actions::goTo)));
			Act folds = screen.folds();
			if (folds != null) {
				acts.add(new Act(folds.title(), folds.icon(),
						() -> actions.overCode(folds.run())));
			}
			acts.add(new Act(activity.getString(R.string.add_uniform),
					R.drawable.ic_add,
					() -> actions.overCode(actions::add)));
		}
		ProjectFile file = file();
		if (file != null && screen.open().hasText() && saysLanguage(file)) {
			acts.add(new Act(activity.getString(R.string.language_of_file,
					nameOf(file.getProject().language(file.getPath()))),
					R.drawable.ic_code, () -> chooseLanguage(file)));
		}
		return acts;
	}

	// The ending of a shader says it, and one of another shading language
	// is not run.
	private static boolean saysLanguage(@NonNull ProjectFile file) {
		ShaderLanguage listed = ShaderLanguage.listed(
				file.getPath().getFileName());
		return listed != ShaderLanguage.GLSL &&
				listed != ShaderLanguage.UNSUPPORTED;
	}

	private static final ShaderLanguage[] LANGUAGES = {ShaderLanguage.TEXT,
			ShaderLanguage.MARKDOWN, ShaderLanguage.JSON, ShaderLanguage.GLSL};

	@NonNull
	private String nameOf(@NonNull ShaderLanguage language) {
		return switch (language) {
			case MARKDOWN -> "Markdown";
			case JSON -> "JSON";
			case GLSL -> "GLSL";
			case TEXT, UNSUPPORTED -> activity.getString(
					R.string.language_text);
		};
	}

	private void chooseLanguage(@NonNull ProjectFile file) {
		String[] names = new String[LANGUAGES.length];
		int now = -1;
		ShaderLanguage language = file.getProject().language(file.getPath());
		for (int i = 0; i < names.length; ++i) {
			names[i] = nameOf(LANGUAGES[i]);
			now = LANGUAGES[i] == language ? i : now;
		}
		int checked = now;
		actions.overCode(() -> new MaterialAlertDialogBuilder(activity)
				.setTitle(R.string.language)
				.setSingleChoiceItems(names, checked, (dialog, which) -> {
					file.getProject().chooseLanguage(file.getPath(),
							LANGUAGES[which]);
					dialog.dismiss();
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show());
	}

	@NonNull
	private List<Act> thePicture() {
		List<Act> acts = new ArrayList<>();
		if (screen.open().hasText()) {
			acts.add(new Act(activity.getString(R.string.resolution),
					R.drawable.ic_resolution,
					shaderViewManager.passesOrQuality(),
					false, () -> actions.overCode(showPasses)));
		}
		ShaderStates kept = screen.keptStates();
		if (kept.count() > 0) {
			acts.add(new Act(activity.getString(R.string.go_back),
					R.drawable.ic_undo,
					kept::showGoBack));
			acts.add(new Act(activity.getString(R.string.states_title),
					R.drawable.ic_history, String.valueOf(kept.count()),
					false, kept::show));
		}
		return acts;
	}

	@Override
	public void opens(@NonNull Runnable changed) {
		screen.keptStates().look(changed);
		String id = screen.aboutOpen();
		if (id != null) {
			drawer.about().look(id, screen.isExampleOpen(), () -> {
				changed.run();
				describing.read(changed);
			});
		}
	}

	@Override
	public void lastOpened(@NonNull Consumer<List<Projects.Seen>> opened) {
		// The open one is none of them.
		projects.lastOpened(MOST_SEEN + 1, all -> {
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
	public void showAll() {
		actions.overCode(drawer::showAll);
	}
}
