package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.Copies.On;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.OwnNumbers;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Ran;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.SourceAssembly;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.tuning.Adjusting;
import de.markusfisch.android.shadereditor.widget.RanWords;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * What the app keeps of files besides their text, as the database
 * kept it of its shaders: the picture of a shader of any folder, and
 * for the library's files the quality each runs at and whether the
 * wallpaper shows it. A picture is kept with the revision of what it
 * was made of: the text it shows and the files that text was built
 * with. A file that runs without a picture of what storage holds of
 * these gets one of its first frame, as do the pass files it runs
 * through, and a file written one of what
 * it draws, while that is made of the texts written. Call it on the
 * main thread; nothing it hears after it was destroyed does anything.
 */
public final class LibraryLooks {
	/** Gets the quality to run at. */
	public interface Quality {
		void run(float quality);
	}

	private final Context context;
	private final Projects projects;
	private final ShaderViewManager view;
	private final Runnable kept;
	private final Pictured pictured;
	private final Consumer<Said> told;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final ExecutorService reading = Executors.newSingleThreadExecutor();
	// The files of the library the wallpaper shows, once read.
	@NonNull
	private Copies copies = Copies.NONE;
	// How they and those before them ran, of each screen; null until read.
	@Nullable
	private List<Ran> ranAtHome;
	private List<Ran> ranOnLock = List.of();
	private int runs;
	private final LastRun lastRun = new LastRun();
	// What the preview was given last, made of the texts of ranGeneration.
	@Nullable
	private String ranKey;
	@Nullable
	private ProjectPath ranPath;
	@Nullable
	private OpenProject.Build ranBuild;
	private OpenProject ranProject;
	private int ranGiven;
	// The shaders with a picture from before another value was chosen for a
	// control, until a picture is there: a request on the way may be dropped
	// for a newer run. Told on the GL thread too. It outlives the screen: a
	// turn drops the request like any newer run.
	private final ConcurrentMap<Adjusting.Shader, Object> tuned;
	// Asks for the picture of what runs, while storage has not said yet
	// whether there is one.
	@Nullable
	private Runnable undecided;
	// Counts the qualities and limits kept: a read asked before one may
	// have found the one before it.
	private int keeps;
	private boolean destroyed;

	// Whether the run asked last came before the library was known, so that
	// it has not the quality kept there. The library stays known as long as
	// the process: a screen made again by a turn runs with it at once.
	static final class LastRun {
		private boolean missed;

		void asked(@Nullable String library) {
			missed = library == null;
		}

		// library is known now; shown is the folder of what runs.
		boolean missed(@NonNull String library, @Nullable String shown) {
			return missed && library.equals(shown);
		}
	}

	/** Hears a picture kept for a file of a folder. */
	public interface Pictured {
		void pictured(@NonNull String key, @NonNull ProjectPath path,
				@NonNull byte[] png);
	}

	/**
	 * @param kept     called when something was kept that a list shows,
	 *                 such as the wallpaper
	 * @param pictured called with a picture kept for a file, which is
	 *                 all a list needs to show it: nothing is read again
	 * @param told     called with why something could not be kept
	 * @param tuned    the pictures owed to a tuned control, of the
	 *                 screen before if there was one
	 */
	public LibraryLooks(@NonNull Context context, @NonNull Projects projects,
			@NonNull ShaderViewManager view, @NonNull Runnable kept,
			@NonNull Pictured pictured, @NonNull Consumer<Said> told,
			@NonNull ConcurrentMap<Adjusting.Shader, Object> tuned) {
		this.tuned = tuned;
		this.context = context.getApplicationContext();
		this.projects = projects;
		this.view = view;
		this.kept = kept;
		this.pictured = pictured;
		this.told = told;
		// Left before storage answered: asked later, it would get none.
		view.setLeaving(() -> {
			if (undecided != null) {
				undecided.run();
				undecided = null;
			}
		});
	}

	/** The library is known: files of other folders get none of this. */
	public void onLibrary() {
		readCopies(() -> {
		});
	}

	/**
	 * Return whether what runs, of the folder shown, was asked for before
	 * library was known, and so has to run again at the quality kept there.
	 */
	public boolean missed(@NonNull String library, @Nullable String shown) {
		return lastRun.missed(library, shown);
	}

	/**
	 * Hand run the quality to run running of the folder key at: the one
	 * the library keeps for it, else fallback. Of several runs asked,
	 * only the last is answered: an older run is replaced by a newer.
	 */
	public void quality(@Nullable String key, @Nullable ProjectPath running,
			float fallback, @NonNull Quality run) {
		int asked = ++runs;
		lastRun.asked(projects.libraryKey());
		read(key, running, fallback, (quality, limit) -> {
			if (asked == runs) {
				// Kept with the shader like its quality; none outside
				// the library.
				view.setFrameRateLimit(limit);
				run.run(quality);
			}
		});
	}

	/**
	 * Keep the most frames a second for running of the folder key, none
	 * for 0, if in the library, and draw it so from now on.
	 */
	public void keepFrameRateLimit(@Nullable String key,
			@Nullable ProjectPath running, int limit) {
		++keeps;
		view.setFrameRateLimit(limit);
		if (inLibrary(key) && running != null) {
			projects.setFrameRateLimit(running, limit, this::tell);
		}
	}

	// What the library keeps for running of the folder key.
	private interface Kept {
		void kept(float quality, int frameRateLimit);
	}

	// The quality and the most frames a second the library keeps for
	// running of the folder key, else fallback and none; every request
	// is answered, unless destroyed first. It is read where they are
	// kept, after every keep asked before; one kept while it was read
	// has it read again, so a run never brings back what was chosen
	// before.
	private void read(@Nullable String key, @Nullable ProjectPath running,
			float fallback, @NonNull Kept answer) {
		if (!inLibrary(key) || running == null) {
			answer.kept(fallback, 0);
			return;
		}
		int asked = keeps;
		projects.looks(running, looks -> {
			if (destroyed) {
				return;
			} else if (asked != keeps) {
				read(key, running, fallback, answer);
				return;
			}
			answer.kept(looks.quality(), looks.frameRateLimit());
		});
	}

	/** Keep quality for running of the folder key, if in the library. */
	public void keepQuality(@Nullable String key,
			@Nullable ProjectPath running, float quality) {
		++keeps;
		if (inLibrary(key) && running != null) {
			projects.setQuality(running, quality, this::tell);
		}
	}

	/** The file at path of the folder key runs, made of build of project. */
	public void ran(@Nullable String key, @Nullable ProjectPath path,
			@Nullable OpenProject project, @Nullable OpenProject.Build build) {
		if (path == null || key == null || project == null || build == null) {
			return;
		}
		Preparation preparation = build.preparation();
		if (preparation != null && preparation.temporary()) {
			// Of an update that is being decided: no picture is taken.
			ranKey = null;
			ranBuild = null;
			undecided = null;
			return;
		}
		ranKey = key;
		ranPath = path;
		ranProject = project;
		ranBuild = build;
		int given = ranGiven = view.given();
		String stored = build.isCurrent(project, path)
				? made(path, project.stored(path), project, build)
				: null;
		// The pass files it runs through have no other time to get one.
		Map<ProjectPath, String> passes = passes(path, project, build);
		boolean stays = stays(key, build);
		Runnable ask = undecided = () -> {
			// Not of what took over meanwhile.
			if (!stays && !destroyed && view.given() == given) {
				capture(key, path, null, stored);
			}
		};
		execute(() -> {
			Previews previews = projects.previews(key);
			boolean missing = previews != null &&
					missing(previews, path, stored);
			Map<ProjectPath, String> without = old(key, passes);
			handler.post(() -> {
				if (undecided != ask) {
					return;
				}
				undecided = null;
				if (missing || isTuned(key, path)) {
					ask.run();
				}
				if (!destroyed && view.given() == given) {
					capturePasses(key, without);
				}
			});
		});
	}

	/**
	 * The picture of what runs once more, where it goes on from the one
	 * before: its first was taken before there was a past, such as what
	 * is painted later. Also one still owed to a tuned control.
	 */
	public void retake() {
		String stored = shownStored();
		Preparation preparation = stored != null
				? ranBuild.preparation()
				: null;
		if (preparation == null || preparation.plan() == null) {
			return;
		}
		boolean past = false;
		for (RenderPlan.Pass pass : preparation.plan().passes()) {
			past |= pass.history() || pass.loop() != null;
		}
		if (past || isTuned(ranKey, ranPath)) {
			capture(ranKey, ranPath, null, stored);
		}
	}

	/**
	 * Another value was chosen for a control of shader: it draws other
	 * numbers, though its text is the same, so its picture is an old one.
	 */
	public void tuned(@NonNull Adjusting.Shader shader) {
		tuned.put(shader, new Object());
	}

	/**
	 * The preview was given what runs once more, with other numbers, and as
	 * uniforms while the panel is open: once closed, its picture is taken.
	 */
	public void adjusted(boolean open) {
		ranGiven = view.given();
		String stored = open || !isTuned(ranKey, ranPath)
				? null
				: shownStored();
		if (stored != null) {
			capture(ranKey, ranPath, null, stored);
		}
	}

	private boolean isTuned(@Nullable String key, @Nullable ProjectPath path) {
		return key != null && path != null &&
				tuned.containsKey(new Adjusting.Shader(key, path));
	}

	// What a picture of what is on screen would be of, or null where none is
	// to be taken of it.
	@Nullable
	private String shownStored() {
		return destroyed || ranBuild == null || view.given() != ranGiven ||
				!ranBuild.isCurrent(ranProject, ranPath) ||
				stays(ranKey, ranBuild)
				? null
				: made(ranPath, ranProject.stored(ranPath), ranProject,
						ranBuild);
	}

	// The picture that came with an example of sound shows it with music; a
	// run here likely hears none, and its picture is dark.
	private boolean stays(@NonNull String key,
			@NonNull OpenProject.Build build) {
		return projects.isExamples(key) && hears(build);
	}

	private static boolean hears(@NonNull OpenProject.Build build) {
		Preparation preparation = build.preparation();
		if (preparation == null || preparation.plan() == null) {
			return false;
		}
		for (RenderPlan.Pass pass : preparation.plan().passes()) {
			for (RenderPlan.Input input : pass.inputs()) {
				String word = input.source().word();
				if (HostDirective.MICROPHONE.equals(word) ||
						HostDirective.PLAYBACK.equals(word)) {
					return true;
				}
			}
		}
		return false;
	}

	// One that came with the app is replaced by what it draws here. None is
	// taken while there is no room to look.
	static boolean missing(@NonNull Previews previews,
			@NonNull ProjectPath path, @Nullable String stored) {
		return Room.orElse(() -> {
			Previews.Picture picture = previews.get(path);
			return picture == null || !picture.shows(stored);
		}, false);
	}

	// What a picture of path made of build is of: own, the revision of its
	// text in storage, and behind it one of the other files read, so that a
	// changed include makes the picture an old one. Null while one of them
	// is not written.
	@Nullable
	private static String made(@NonNull ProjectPath path,
			@Nullable String own, @NonNull OpenProject project,
			@NonNull OpenProject.Build build) {
		Preparation preparation = build.preparation();
		if (own == null || preparation == null) {
			return own;
		}
		Map<String, String> others = new TreeMap<>();
		for (SourceAssembly.Dependency used : preparation.uses()) {
			ProjectPath file = used.path();
			if (file.equals(path)) {
				continue;
			}
			String revision = used.revision();
			if (project.document(file) != null) {
				revision = project.stored(file);
				if (revision == null) {
					return null;
				}
			}
			others.put(file.toString(), String.valueOf(revision));
		}
		return others.isEmpty() ? own
				: own + " " + Integer.toHexString(others.toString().hashCode());
	}

	// The pass files of build beside path, each with the revision of its
	// text in storage; not one whose text is not written.
	@NonNull
	private static Map<ProjectPath, String> passes(@NonNull ProjectPath path,
			@NonNull OpenProject project, @NonNull OpenProject.Build build) {
		Map<ProjectPath, String> passes = new LinkedHashMap<>();
		Preparation preparation = build.preparation();
		if (preparation == null || preparation.plan() == null ||
				!build.holds(project, path)) {
			return passes;
		}
		Map<ProjectPath, String> read = new HashMap<>();
		for (SourceAssembly.Dependency used : preparation.uses()) {
			read.put(used.path(), used.revision());
		}
		for (RenderPlan.Program program : preparation.plan().programs()) {
			ProjectPath file = program.file();
			Document document = project.document(file);
			String revision = document == null ? read.get(file)
					: document.text() == build.texts().get(file)
					? project.stored(file) : null;
			String made = made(file, revision, project, build);
			if (!file.equals(path) && made != null) {
				passes.put(file, made);
			}
		}
		return passes;
	}

	/**
	 * The files written, or saved on request, of project of the folder
	 * key: while what draws is made of the texts written, the file that
	 * runs gets the final picture and each other the one of its pass.
	 */
	public void saved(@Nullable String key, @NonNull OpenProject project,
			@NonNull Collection<ProjectPath> saved) {
		if (key == null || !key.equals(ranKey) || ranBuild == null ||
				!ranBuild.isCurrent(project, ranPath) ||
				view.given() != ranGiven) {
			return;
		}
		String stored = made(ranPath, project.stored(ranPath),
				project, ranBuild);
		if (stored != null) {
			capture(key, ranPath, null, stored);
		}
		for (ProjectPath path : saved) {
			stored = made(path, project.stored(path), project, ranBuild);
			if (stored != null && !path.equals(ranPath)) {
				capture(key, path, path, stored);
			}
		}
		// A pass that reads one of them draws something else now.
		Map<ProjectPath, String> passes = passes(ranPath, project, ranBuild);
		passes.keySet().removeAll(saved);
		int given = ranGiven;
		execute(() -> {
			Map<ProjectPath, String> old = old(key, passes);
			handler.post(() -> {
				if (!destroyed && view.given() == given) {
					capturePasses(key, old);
				}
			});
		});
	}

	// Those of passes that have no picture of what they are made of now.
	@NonNull
	private Map<ProjectPath, String> old(@NonNull String key,
			@NonNull Map<ProjectPath, String> passes) {
		Previews previews = projects.previews(key);
		Map<ProjectPath, String> old = new LinkedHashMap<>();
		for (Map.Entry<ProjectPath, String> pass : passes.entrySet()) {
			if (previews != null &&
					missing(previews, pass.getKey(), pass.getValue())) {
				old.put(pass.getKey(), pass.getValue());
			}
		}
		return old;
	}

	// Each from the next frame that is drawn.
	private void capturePasses(@NonNull String key,
			@NonNull Map<ProjectPath, String> passes) {
		for (Map.Entry<ProjectPath, String> pass : passes.entrySet()) {
			capture(key, pass.getKey(), pass.getKey(), pass.getValue());
		}
	}

	/**
	 * Tell done whether the wallpaper the system shows is made of one of
	 * the files written of the folder key, so that saving them leaves the
	 * home screen as it was, and whether that is the file running runs.
	 */
	public void wallpaperReads(@Nullable String key,
			@Nullable ProjectPath running,
			@NonNull Collection<ProjectPath> written,
			@NonNull FileTexts.Callback<WallpaperSnapshots.Touched> done) {
		WallpaperSnapshots.Touched none =
				new WallpaperSnapshots.Touched(false, false);
		if (!inLibrary(key) || written.isEmpty() ||
				!ShaderWallpaperService.isActive(context)) {
			done.done(none);
			return;
		}
		execute(() -> {
			WallpaperSnapshots.Touched touched = Room.orElse(() ->
					projects.wallpaper().touched(written, running), none);
			handler.post(() -> {
				if (!destroyed) {
					done.done(touched);
				}
			});
		});
	}

	/**
	 * Where what draws is made of the texts of project of the folder key
	 * as they are now, and the wallpaper the system shows was made of
	 * others, tell done; else nothing.
	 */
	public void wallpaperBehind(@Nullable String key,
			@NonNull OpenProject project,
			@NonNull FileTexts.Callback<WallpaperSnapshots.Touched> done) {
		if (key == null || !key.equals(ranKey) || ranBuild == null ||
				!ranBuild.isCurrent(project, ranPath) ||
				view.given() != ranGiven || !inLibrary(key) ||
				!ShaderWallpaperService.isActive(context)) {
			return;
		}
		Preparation preparation = ranBuild.preparation();
		if (preparation == null) {
			return;
		}
		// What has no document was not typed into.
		Set<ProjectPath> typed = new HashSet<>();
		if (project.document(ranPath) != null) {
			typed.add(ranPath);
		}
		for (SourceAssembly.Dependency used : preparation.uses()) {
			if (project.document(used.path()) != null) {
				typed.add(used.path());
			}
		}
		ProjectPath running = ranPath;
		OwnNumbers.Source numbers = projects.numbers(project,
				UniformTable.builtins());
		projects.onLibrary(library -> projects.wallpaper().differs(
				preparation, typed, running, numbers), problem -> null,
				touched -> {
					if (!destroyed && touched != null && touched.reads()) {
						done.done(touched);
					}
				});
	}

	/** What Android shows now of the copies read last. */
	@NonNull
	Shown shown() {
		return LiveWallpaper.shown(context, copies);
	}

	/**
	 * How file of the library ran as the wallpaper, null for no word, empty
	 * until it is read.
	 */
	@Nullable
	CharSequence howItRan(@NonNull Context context,
			@NonNull ProjectPath file) {
		return ranAtHome == null ? "" : RanWords.of(context, file, shown(),
				copies.own(), ranAtHome, ranOnLock);
	}

	/** The copy the home screen shows now, null where it shows none. */
	@Nullable
	WallpaperSnapshots.Snapshot atHome() {
		return ShaderWallpaperService.isAtHome(context) ? copies.atHome()
				: null;
	}

	/** What file of the folder key is to Shown: null for no file of it. */
	@Nullable
	ProjectPath known(@Nullable String key, @Nullable ProjectPath file) {
		return inLibrary(key) ? file : null;
	}

	/** Read again what the settings may have changed, then run then. */
	void lookAgain(@NonNull Runnable then) {
		Copies before = copies;
		readCopies(() -> {
			if (!before.equals(copies)) {
				kept.run();
			}
			then.run();
		});
	}

	/** Take the copy set last off the lock screen; done as installed. */
	void undoLockScreen(@NonNull FileTexts.Callback<String> done) {
		projects.undoLockScreen(problem -> installed(On.LOCK, problem, done));
	}

	/**
	 * Make what project of the folder key runs, with the text in its
	 * editor, what the wallpaper shows on on; done gets why it does not, or
	 * null when it does.
	 *
	 * @param fallback the quality where the library keeps none
	 */
	public void setWallpaper(@NonNull On on, @Nullable String key,
			@NonNull OpenProject project, float fallback,
			@NonNull FileTexts.Callback<String> done) {
		// A tap right after the app came back waits for the files.
		project.whenRefreshed(() -> install(on, key, project, fallback,
				done));
	}

	private void install(@NonNull On on, @Nullable String key,
			@NonNull OpenProject project, float fallback,
			@NonNull FileTexts.Callback<String> done) {
		if (destroyed) {
			return;
		}
		ProjectPath entry = project.running();
		if (entry == null) {
			done.done(context.getString(R.string.nothing_runs_here));
			return;
		}
		// What the engine said of this very text: the compiler of the GPU
		// has refused it, and the wallpaper is not set to what does not draw.
		if (project.failed().contains(entry)) {
			done.done(context.getString(R.string.wallpaper_shader_has_errors));
			return;
		}
		boolean ofLibrary = inLibrary(key);
		OwnNumbers.Source numbers = projects.numbers(project,
				UniformTable.builtins());
		project.prepare(UniformTable.builtins(), build -> {
			Preparation preparation = build != null
					? build.preparation()
					: null;
			// A request of its own: a run asked for meanwhile must not
			// replace it, nor it the run.
			read(key, entry, fallback, (quality, limit) -> projects.setWallpaper(
					first(context, on), preparation, entry, quality, limit,
					ofLibrary ? entry : null,
					ofLibrary ? null : project.name(), numbers, project.id(),
					problem -> installed(on, problem, done)));
		});
	}

	/**
	 * Make whole, a shader of any folder or somebody else's, what the
	 * wallpaper shows on on, as it is stored; done gets why it does not, or
	 * null.
	 */
	public void setWallpaper(@NonNull On on, @NonNull Projects.Whole whole,
			@NonNull FileTexts.Callback<String> done) {
		String key = whole.zip() == null ? whole.key() : null;
		read(key, whole.entry(), 1f, (quality, limit) -> projects.setWallpaper(
				first(context, on), whole, quality, limit, UniformTable.builtins(),
				problem -> installed(on, problem, done)));
	}

	/** On on, but where Android shows ours nowhere for that as well. */
	@NonNull
	public static On first(@NonNull Context context, @NonNull On on) {
		return on == On.LOCK && !ShaderWallpaperService.isActive(context)
				? On.LOCK_FIRST : on;
	}

	// done runs once it is known what is shown now.
	private void installed(@NonNull On on, @Nullable Said problem,
			@NonNull FileTexts.Callback<String> done) {
		if (destroyed) {
			return;
		}
		if (problem != null) {
			done.done(words(problem));
			return;
		}
		showsInstalled(first(context, on));
		setAnother(done);
	}

	private void setAnother(@NonNull FileTexts.Callback<String> done) {
		readCopies(() -> {
			kept.run();
			done.done(null);
		});
	}

	/**
	 * Make a shader of the database what the wallpaper shows: the
	 * snapshot a file installed, which the service would show first,
	 * is removed, then set sets the shader. done gets why it was not,
	 * or null.
	 */
	public void setDatabaseWallpaper(@NonNull Runnable set,
			@NonNull FileTexts.Callback<String> done) {
		projects.clearWallpaper(problem -> {
			if (destroyed) {
				return;
			}
			if (problem == null) {
				set.run();
				setAnother(done);
			} else {
				done.done(words(problem));
			}
		});
	}

	// Why not, in the reader's words; null stays null.
	@Nullable
	private String words(@Nullable Said problem) {
		return problem == null ? null : SaidWords.of(context, problem);
	}

	public void destroy() {
		destroyed = true;
		handler.removeCallbacksAndMessages(null);
		reading.shutdownNow();
	}

	/**
	 * Have the wallpaper service look again at what was installed on on: it
	 * shows that while no shader of the database is set.
	 */
	public static void showsInstalled(@NonNull On on) {
		if (on != On.HOME) {
			ShaderWallpaperService.lockScreenChanged();
		}
		if (on == On.LOCK) {
			return;
		}
		if (ShaderEditorApp.preferences.getWallpaperShader() == 0) {
			// Only a change is heard.
			ShaderEditorApp.preferences.setWallpaperShader(-1);
		}
		ShaderEditorApp.preferences.setWallpaperShader(0);
	}

	private boolean inLibrary(@Nullable String key) {
		return projects.isLibrary(key);
	}

	private record Read(Copies copies, List<Ran> atHome, List<Ran> onLock) {
	}

	private void readCopies(@NonNull Runnable then) {
		long id = ShaderEditorApp.preferences.getWallpaperShader();
		// On the queue the projects work on: after what follows a rename,
		// deletion or restore, and in the order asked.
		projects.onLibrary(library -> new Read(projects.copies(id),
						projects.wallpaper().ran(),
						projects.lockScreen().ran()),
				problem -> new Read(Copies.NONE, List.of(), List.of()),
				read -> {
					if (!destroyed) {
						copies = read.copies;
						ranAtHome = read.atHome;
						ranOnLock = read.onLock;
						then.run();
					}
				});
	}

	// The preview answers after its next complete frame, with the picture
	// of the pass of file, or the final one for null. It is kept from the
	// thread that answers: left, as by a turn, that is the GL thread, before
	// the main thread does anything else.
	private void capture(@NonNull String key, @NonNull ProjectPath path,
			@Nullable ProjectPath file, @Nullable String revision) {
		Adjusting.Shader shader = new Adjusting.Shader(key, path);
		if (view.tries()) {
			// Nothing of that is kept: the picture is owed until it ends.
			if (file == null) {
				tuned.put(shader, new Object());
			}
			return;
		}
		Object owed = file == null ? tuned.get(shader) : null;
		view.requestThumbnail(file, png -> {
			if (png == null) {
				return;
			}
			// Not where another value was chosen meanwhile.
			if (owed != null) {
				tuned.remove(shader, owed);
			}
			projects.setPreview(key, path, revision, png, problem -> {
				tell(problem);
				if (problem == null && !destroyed) {
					pictured.pictured(key, path, png);
				}
			});
		});
	}

	private void tell(@Nullable Said problem) {
		if (problem != null && !destroyed) {
			told.accept(problem);
		}
	}

	private void execute(@NonNull Runnable task) {
		try {
			reading.execute(task);
		} catch (RejectedExecutionException e) {
			// Destroyed.
		}
	}
}
