package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.AttachInput;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.editor.NewText;
import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.FileLinks;
import de.markusfisch.android.shadereditor.project.AssetProjectFiles;
import de.markusfisch.android.shadereditor.fragment.WordDocs;
import de.markusfisch.android.shadereditor.graphics.PictureSize;
import de.markusfisch.android.shadereditor.graphics.ProjectPicture;
import de.markusfisch.android.shadereditor.navigation.Face;
import de.markusfisch.android.shadereditor.navigation.Moves;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.project.ChosenValues;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HostCompletion;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.LibraryUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.PassOutputs;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.resource.Resources;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.widget.DocsSheet;
import de.markusfisch.android.shadereditor.widget.GoToSheet;
import de.markusfisch.android.shadereditor.widget.LookSheet;
import de.markusfisch.android.shadereditor.widget.SaidWords;

/**
 * The files around the file of a folder in the editor. A folder is
 * listed off the main thread the first time a path in it is completed,
 * and kept; it is listed again, while the old listing serves, each time
 * the caret enters a path, so that files made since are seen. A rename
 * or deletion, or another file shown, drops the listings. The file the
 * caret rests on goes to the strip with its picture, read off the main
 * thread. Main thread only.
 */
final class ProjectLinks implements FileLinks {
	interface Host {
		// The formats the picture's context draws into.
		Set<HostDirective.Format> drawnFormats();

		// The completions when null.
		void showReference(@Nullable ExtraKeysManager.Reference reference);

		/** Whether an include of a library is being typed. */
		void offerLibrary(boolean typing);

		// At line, from 1, or where its caret is when 0, with the caret at
		// column, from 0, or in it for -1.
		void open(@NonNull ProjectPath path, int line, int column);

		// Counts the files asked for, however, also one not shown yet.
		int asked();

		// The key back to the place named name, or to line of the file shown,
		// from 1, when name is null; none when back is null.
		void showBack(@Nullable String name, int line,
				@Nullable Runnable back);

		// Show document, of the file at place, over the file shown.
		void look(@NonNull LookSheet.Place place, @NonNull OpenProject project,
				@NonNull Document document, @Nullable String note,
				@Nullable LookSheet.Origin from);

		// Show the list of from again, once the file it was asked in shows.
		void again(@NonNull LookSheet.Origin from);

		// Say what an include file holds, in the sheet of Look up.
		void lookUp(@NonNull DocsSheet.Content content);

		// A file was made: build what runs again, and list the file where the
		// files are listed.
		void made();

		void failed(@NonNull String message);

		/** Add the library folder of lib/, of which the manifest says value. */
		// missing: the path below lib/ of the file that is not there.
		void bringLibrary(@NonNull String missing, @NonNull String value);

		// Files of folder, a published library, are missing: what is there is
		// compared before anything takes its place.
		void compareLibrary(@NonNull ProjectPath folder);

		// See FileLinks.undo.
		void undo(@NonNull Document.Link link);

		// Open Add to shader for sampler of file, in the folder shown, on the
		// page Shaders when shaders.
		void attachInput(@NonNull ProjectPath file, @NonNull String sampler,
				@Nullable String samplerType, boolean shaders);
	}

	// Shows a pass full size in place of its picture: the engine's, once it
	// can. Without one, Show is not offered.
	interface PassShow {
		void show(@NonNull ProjectPath pass);
	}

	// The pictures kept, by path: a few lines' worth.
	private static final int KEPT = 16;
	// More than a row holds.
	private static final int MAX_NAMES = 40;

	private final ExecutorService listings =
			Executors.newSingleThreadExecutor();
	private final Handler handler = new Handler(Looper.getMainLooper());
	// By path, the root as "".
	private final Map<String, List<HostCompletion.Entry>> listed =
			new HashMap<>();
	private final Set<String> listing = new HashSet<>();
	// Since the caret last entered a path.
	private final Set<String> fresh = new HashSet<>();
	// The manifests that were asked for, to say where libraries are from.
	private final Set<ProjectPath> manifests = new HashSet<>();
	private final LruCache<ProjectPath, Bitmap> pictures =
			new LruCache<>(KEPT);
	private final Set<ProjectPath> unpictured = new HashSet<>();
	// In order.
	private final List<OpenProject.Renamed> renames = new ArrayList<>();
	@NonNull
	private final Context context;
	// The libraries the app brings.
	@NonNull
	private final AssetProjectFiles bundled;
	@NonNull
	private final ProjectHolds holds;
	@NonNull
	private final Host host;
	// In pixels.
	private final int size;
	@Nullable
	private PassShow passShow;
	@Nullable
	private OpenProject project;
	@Nullable
	private ProjectPath file;
	@Nullable
	private Runnable changed;
	@Nullable
	private Runnable relisted;
	@Nullable
	private HostCompletion.Named pointed;
	private int pointedLine;
	@Nullable
	private String pointedNames;
	// The sampler whose input Replace changes, where it is offered.
	@Nullable
	private String replacing;
	@Nullable
	private WayBack way;
	// Of the last rename or deletion heard of.
	private int heard;
	// Told once the texts of the generation awaited are built, or null.
	@Nullable
	private FileTexts.Callback<Boolean> afterBuild;
	private int awaited;
	private final PassNames passNames = new PassNames(new PassNames.Files() {
		@Nullable
		@Override
		public PassNames.Text text(@NonNull ProjectPath path) {
			Document document = document(path);
			return document != null ? new PassNames.Text(document,
					document.revision(),
					() -> document.text().toString()) : null;
		}

		@Override
		public void load(@NonNull ProjectPath path, @NonNull Runnable done) {
			int asked = generation;
			ProjectLinks.this.load(List.of(path), problem -> {
				if (asked == generation) {
					done.run();
				}
			});
		}
	});
	// Counts the forgettings; a listing made before one is void.
	private int generation;
	// Counts what was asked to be shown over the file: the last one is.
	private int looks;
	// The last one asked to be shown and not read yet, and when.
	private LookSheet.Shown coming;
	private int comingLook;
	private int comingFiles;

	ProjectLinks(@NonNull Context context, @NonNull ProjectHolds holds,
			@NonNull Host host) {
		this.context = context.getApplicationContext();
		bundled = AssetProjectFiles.of(context.getAssets(),
				LibraryAdding.BUNDLED);
		this.holds = holds;
		this.host = host;
		size = Math.round(64 * context.getResources()
				.getDisplayMetrics().density);
	}

	// None, and Show is not offered, when null.
	void setPassShow(@Nullable PassShow show) {
		passShow = show;
	}

	// The key back shows where the last jump left from, as long as there is
	// a way back; the holds keep it while the project is held, also for the
	// screen made again after a configuration change.
	void show(@NonNull OpenProject project, @NonNull ProjectPath file) {
		if (project == this.project) {
			changed();
			if (file.equals(this.file)) {
				return;
			}
		} else {
			renames.clear();
			heard = last(project.events(0));
		}
		forget();
		this.project = project;
		this.file = file;
		way = holds.wayBack(project);
		arrive();
	}

	void hide() {
		afterBuild = null;
		forget();
		renames.clear();
		project = null;
		file = null;
		way = null;
		host.showBack("", 0, null);
	}

	// A move makes the listings old.
	void changed() {
		OpenProject open = project;
		if (open == null) {
			return;
		}
		List<OpenProject.Event> events = open.events(heard);
		if (!events.isEmpty()) {
			heard = last(events);
			for (OpenProject.Event event : events) {
				if (event.change() instanceof OpenProject.Renamed renamed) {
					renames.add(renamed);
				}
			}
			forget();
		}
	}

	private void forget() {
		++generation;
		listed.clear();
		listing.clear();
		fresh.clear();
		manifests.clear();
		passNames.forget();
		pictures.evictAll();
		unpictured.clear();
		point(null, 0);
	}

	void destroy() {
		hide();
		listings.shutdownNow();
	}

	@NonNull
	@Override
	public ProjectPath file() {
		if (file == null) {
			throw new IllegalStateException("No file shown");
		}
		return file;
	}

	@Override
	public Set<HostDirective.Format> drawnFormats() {
		return host.drawnFormats();
	}

	@Override
	public boolean canAttachInput() {
		return project != null && file != null && !project.isSingleFile() &&
				project.storage().access() != OpenProject.Access.READ_ONLY &&
				InsertTexture.Target.of(project, file, "").isShader();
	}

	@Override
	public void attachInput(@NonNull String sampler, boolean shaders) {
		Document document = project != null && file != null
				? project.document(file)
				: null;
		if (file != null) {
			host.attachInput(file, sampler, document != null
					? AttachInput.type(document.text().toString(), sampler)
					: null, shaders);
		}
	}

	@Nullable
	@Override
	public String missingLibrary(@NonNull ProjectPath path) {
		ProjectPath folder = libraryOf(path);
		return folder != null && source(folder) != null &&
				lackingLibrary(path) == null ? folder.getFileName() : null;
	}

	// Known only of one the app brings; a published one is looked at when it
	// is here.
	@Nullable
	@Override
	public String lackingLibrary(@NonNull ProjectPath path) {
		ProjectPath folder = libraryOf(path);
		String value = folder != null ? source(folder) : null;
		return value != null && LibraryAdding.isBundled(value) &&
				!bundled.exists(ProjectPath.of(belowLib(folder, path)))
				? folder.getFileName() : null;
	}

	@NonNull
	private static String belowLib(@NonNull ProjectPath folder,
			@NonNull ProjectPath path) {
		return folder.getFileName() +
				path.toString().substring(folder.toString().length());
	}

	@Override
	public void bringLibrary(@NonNull ProjectPath path) {
		ProjectPath folder = libraryOf(path);
		String source = folder != null ? source(folder) : null;
		if (source == null) {
			return;
		}
		// What is there may be the user's: the sheet of an update names it.
		if (list(folder).isEmpty()) {
			host.bringLibrary(belowLib(folder, path), source);
		} else {
			host.compareLibrary(folder);
		}
	}

	// The folder in a lib/ that path is in, or null.
	@Nullable
	private static ProjectPath libraryOf(@NonNull ProjectPath path) {
		for (String folder = path.getFolder(); !folder.isEmpty();
				folder = ProjectPath.of(folder).getFolder()) {
			if (LibraryUpdate.manifestOf(ProjectPath.of(folder)) != null) {
				return ProjectPath.of(folder);
			}
		}
		return null;
	}

	// Where the library folder, of which a file is missing, can be had from;
	// null also until its place and the manifest are read.
	@Nullable
	private String source(@NonNull ProjectPath folder) {
		OpenProject open = project;
		if (open == null || open.isSingleFile() || list(folder) == null ||
				open.storage().access() == OpenProject.Access.READ_ONLY) {
			return null;
		}
		ProjectPath manifest = LibraryUpdate.manifestOf(folder);
		Document document = open.document(manifest);
		if (document == null) {
			if (manifests.add(manifest)) {
				int asked = generation;
				open.load(manifest, ProjectStore.UNKNOWN, problem -> {
					if (asked == generation && problem == null &&
							changed != null) {
						changed.run();
					}
				});
			}
			return null;
		}
		String value = LibraryUpdate.named(document.text().toString(),
				folder.getFileName());
		return value == null || value.startsWith("../") ||
				!LibraryAdding.isBundled(value) &&
						!CommunityHold.isOffered(context) ? null : value;
	}

	// The first sampler of the file shown that reads image; null where
	// Replace is not offered.
	@Nullable
	String replaceable(@NonNull ProjectPath image) {
		Document document = canAttachInput() ? project.document(file) : null;
		return document != null
				? AttachInput.annotated(document.text().toString(),
						place(), image)
				: null;
	}

	@Override
	public void refresh() {
		fresh.clear();
	}

	@Override
	public void setListener(@Nullable Runnable changed) {
		this.changed = changed;
	}

	@Nullable
	@Override
	public String noProject() {
		return project != null ? project.noProject() : null;
	}

	@Nullable
	@Override
	public List<HostCompletion.Entry> list(@Nullable ProjectPath folder) {
		String key = folder != null ? folder.toString() : "";
		List<HostCompletion.Entry> entries = listed.get(key);
		OpenProject open = project;
		// A listing older than the caret's entering a path is used while it is
		// made again.
		if ((entries != null && fresh.contains(key)) || open == null ||
				!listing.add(key)) {
			return entries;
		}
		int asked = generation;
		listings.execute(() -> {
			List<HostCompletion.Entry> read = new ArrayList<>();
			for (OpenProject.Item item : open.list(folder).items()) {
				read.add(new HostCompletion.Entry(
						item.path().getFileName(), item.folder()));
			}
			handler.post(() -> {
				if (asked != generation) {
					return;
				}
				listing.remove(key);
				fresh.add(key);
				if (!read.equals(listed.put(key, read))) {
					if (changed != null) {
						changed.run();
					}
					if (relisted != null) {
						relisted.run();
					}
				}
			});
		});
		return entries;
	}

	// Asked again about a path once a folder is listed; see LookTaps.
	void whenListed(@Nullable Runnable listed) {
		relisted = listed;
	}

	// Off the main thread, then done on it, with null for one that cannot be
	// read; dropped where the files changed.
	void picture(@NonNull ProjectPath path,
			@NonNull Consumer<Bitmap> done) {
		OpenProject open = project;
		if (open == null) {
			return;
		}
		int asked = generation;
		listings.execute(() -> {
			Bitmap picture = image(open.files(), path);
			handler.post(() -> {
				if (asked == generation) {
					done.accept(picture);
				}
			});
		});
	}

	@NonNull
	@Override
	public List<String> outputs(@NonNull ProjectPath path) {
		return passNames.of(path, () -> {
			if (changed != null) {
				changed.run();
			}
		});
	}

	@Override
	public void offerLibrary(boolean typing) {
		host.offerLibrary(typing);
	}

	@Override
	public void point(@Nullable HostCompletion.Named named, int line) {
		// The names of an include follow what was read since.
		String names = named != null &&
				named.kind() == HostCompletion.Kind.INCLUDE
				? names(named.path()) : null;
		if (Objects.equals(named, pointed) && line == pointedLine &&
				Objects.equals(names, pointedNames)) {
			return;
		}
		pointedNames = names;
		pointed = named;
		pointedLine = line;
		replacing = null;
		OpenProject open = project;
		if (named == null || open == null) {
			host.showReference(null);
			return;
		}
		ProjectPath path = named.path();
		boolean image = named.kind().isPicture() &&
				FileKind.hint(path.getFileName(), null) == FileKind.PICTURE;
		host.showReference(reference(named, image));
		Document document = file != null ? open.document(file) : null;
		if (named.kind() == HostCompletion.Kind.INPUT && document != null &&
				canAttachInput()) {
			// Off the main thread: it reads the whole text. Where there is no
			// room for that, Replace is not offered.
			Text text = document.text();
			int asked = generation;
			listings.execute(() -> {
				String sampler = Room.orElse(() -> AttachInput.annotated(
						text.toString(), line), null);
				handler.post(() -> {
					if (sampler != null && asked == generation &&
							named.equals(pointed) && line == pointedLine) {
						replacing = sampler;
						host.showReference(reference(named, image));
					}
				});
			});
		}
		if (!named.kind().isPicture() || named.text() ||
				pictures.get(path) != null || unpictured.contains(path)) {
			return;
		}
		int asked = generation;
		listings.execute(() -> {
			Bitmap picture = image
					? image(open.files(), path)
					: preview(open.id(), path);
			handler.post(() -> {
				if (asked != generation) {
					return;
				}
				if (picture != null) {
					pictures.put(path, picture);
				} else {
					unpictured.add(path);
				}
				if (named.equals(pointed)) {
					host.showReference(reference(named, image));
				}
			});
		});
	}

	@NonNull
	private ExtraKeysManager.Reference reference(
			@NonNull HostCompletion.Named named, boolean image) {
		ProjectPath path = named.path();
		PassShow show = passShow;
		// A text is no pass to show.
		boolean code = !named.kind().isPicture() || named.text();
		// From what the last build read; no file is opened for it. An
		// include still being typed has none: there Add library is offered.
		DocsSheet.Content holds = named.kind() == HostCompletion.Kind.INCLUDE
				&& named.closed() && project != null
				? WordDocs.file(path, project.header(path),
				project.declared(path))
				: null;
		return new ExtraKeysManager.Reference(path.getFileName(),
				pictures.get(path),
				code
						? ExtraKeysManager.Reference.Kind.CODE
						: image
						? ExtraKeysManager.Reference.Kind.IMAGE
						: ExtraKeysManager.Reference.Kind.PASS,
				code && !named.text() ? names(path) : null,
				show != null && !code && !image
						? () -> show.show(path)
						: null,
				holds != null ? () -> host.lookUp(holds) : null,
				image ? null : () -> look(path, 0, 0, null),
				replacing != null ? () -> attachInput(replacing, !image && !named.text())
						: null);
	}

	// As the programs of the file shown compile it.
	@Nullable
	private String names(@NonNull ProjectPath path) {
		return project != null ? names(project.declared(path)) : null;
	}

	// Each once, in order, the functions first, without include guards;
	// null where there are none.
	@Nullable
	static String names(@NonNull List<Knowledge.Symbol> declared) {
		Set<String> functions = new LinkedHashSet<>();
		Set<String> others = new LinkedHashSet<>();
		for (Knowledge.Symbol symbol : declared) {
			if (functions.size() == MAX_NAMES) {
				break;
			} else if (symbol.kind() == Knowledge.Kind.FUNCTION) {
				functions.add(symbol.name());
			} else if (others.size() < MAX_NAMES &&
					!GoToSheet.isFlag(symbol)) {
				others.add(symbol.name());
			}
		}
		functions.addAll(others);
		return functions.isEmpty() ? null : String.join(", ", functions);
	}

	@Nullable
	@Override
	public ProjectPath renamed(@NonNull ProjectPath path) {
		String at = path.toString();
		boolean moved = false;
		for (OpenProject.Renamed rename : renames) {
			String from = rename.from().toString();
			if (Moves.within(at, from)) {
				at = Moves.renamed(at, from, rename.to().toString());
				moved = true;
			}
		}
		return moved ? ProjectPath.parse(at).value() : null;
	}

	@Override
	public void create(@NonNull HostCompletion.Missing missing, int line) {
		OpenProject open = project;
		ProjectPath left = file;
		if (open == null) {
			return;
		}
		ProjectPath path = missing.path();
		holds.projects().change(open.id(), files -> {
			byte[] bytes;
			try {
				bytes = NewText.of(missing, files,
						Resources.loadRawResource(context, R.raw.new_shader))
						.getBytes(StandardCharsets.UTF_8);
			} catch (IOException e) {
				return new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
						Said.caught(e));
			}
			return files.write(path, bytes, null);
		}, change -> {
			if (change instanceof ProjectStore.Refused refused) {
				host.failed(context.getString(R.string.nav_cannot_create,
						path.getFileName(), SaidWords.of(context, refused.said())));
			} else if (open == project) {
				forget();
				open.refresh(read -> {
					host.made();
					// A paste goes where the include is, not over it.
					if (missing.kind() == HostCompletion.Kind.INCLUDE) {
						show(path, left, line);
					}
				});
			}
		});
	}

	// The file made at path, with the caret between the lines of its guard,
	// unless the screen has left left, where the way back leads to line.
	private void show(@NonNull ProjectPath path, @Nullable ProjectPath left,
			int line) {
		Document document = left != null && left.equals(file)
				? project.document(left)
				: null;
		if (document == null) {
			return;
		}
		if (way != null) {
			way.push(left, path, document,
					document.text().lineStart(line), null);
		}
		host.open(path, 3, 0);
		showWay();
	}

	@Override
	public void folderTexts(@NonNull OpenProject.Wanted wanted,
			@NonNull FileTexts.Callback<OpenProject.FolderTexts> done) {
		if (project != null) {
			project.folderTexts(wanted, done);
		}
	}

	@Override
	public void definition(int line, int column,
			@NonNull FileTexts.Callback<BuiltTrees.Definition> done) {
		if (project != null && file != null) {
			project.definition(UniformTable.builtins(), file, line, column,
					done);
		}
	}

	@Override
	public void uses(@NonNull OpenProject.Wanted wanted,
			@NonNull OpenProject.FolderTexts folder,
			@NonNull Map<ProjectPath, Text> texts,
			@NonNull List<BuiltTrees.Place> places, int anchor,
			@NonNull FileTexts.Callback<BuiltTrees.Uses> done) {
		if (project != null) {
			project.uses(wanted, UniformTable.builtins(), folder, texts,
					places, anchor, done);
		} else {
			done.done(null);
		}
	}

	// A file left takes its places along: only the jump that led here stays.
	private void arrive() {
		while (top() == null && way.top() != null) {
			way.pop();
		}
		showWay();
	}

	// The list going back shows again, else a line of this file;
	// none without a way back.
	private void showWay() {
		WayBack.Place place = top();
		if (place == null) {
			host.showBack("", 0, null);
			return;
		}
		int line = place.document.text().lineOf(place.offset) + 1;
		host.showBack(place.from != null
						? context.getString(place.from.name())
						: null,
				place.from != null ? 0 : line, this::back);
	}

	@Nullable
	@Override
	public String wayBack() {
		WayBack.Place place = top();
		if (place == null) {
			return null;
		} else if (place.from != null) {
			return context.getString(R.string.a11y_back_to,
					context.getString(place.from.name()));
		}
		return context.getString(R.string.a11y_back_to_line,
				place.document.text().lineOf(place.offset) + 1);
	}

	// The place on top if its jump went to the file shown, or null. A place
	// whose document is no longer that of its file is dropped.
	@Nullable
	private WayBack.Place top() {
		OpenProject open = project;
		WayBack places = way;
		if (open == null || places == null) {
			return null;
		}
		for (WayBack.Place place = places.top(); place != null;
				place = places.top()) {
			place.path = now(place.path);
			place.to = now(place.to);
			if (open.document(place.path) == place.document) {
				return place.to.equals(file) ? place : null;
			}
			places.pop();
		}
		return null;
	}

	@NonNull
	private ProjectPath now(@NonNull ProjectPath path) {
		ProjectPath renamed = renamed(path);
		return renamed != null ? renamed : path;
	}

	@Override
	public void undo(@NonNull Document.Link link) {
		host.undo(link);
	}

	@Override
	public void nameChanged(@NonNull Collection<ProjectPath> files,
			@NonNull String from, @NonNull String to) {
		List<ProjectPath> declaring = new ArrayList<>();
		for (ProjectPath path : files) {
			Document document = document(path);
			String text = document != null ? document.text().toString() : "";
			if (ChosenValues.declares(text, to) &&
					!ChosenValues.declares(text, from)) {
				declaring.add(path);
			}
		}
		if (project != null && !declaring.isEmpty()) {
			holds.projects().constantRenamed(project.id(), declaring, from, to,
					problem -> {
						if (problem != null) {
							host.failed(SaidWords.of(
									context, problem));
						}
					});
		}
	}

	@Override
	public boolean back() {
		WayBack.Place place = top();
		if (place == null) {
			return false;
		}
		way.pop();
		Text text = place.document.text();
		int line = text.lineOf(place.offset);
		host.open(place.path, line + 1, place.offset - text.lineStart(line));
		// Another file is shown once it is there; then its way is.
		if (place.path.equals(file)) {
			showWay();
		} else {
			host.showBack("", 0, null);
		}
		if (place.from != null) {
			host.again(place.from);
		}
		return true;
	}

	@Override
	public void load(@NonNull List<ProjectPath> paths,
			@NonNull FileTexts.Callback<String> done) {
		OpenProject open = project;
		if (open == null) {
			done.done(SaidWords.of(context,
					Said.of(Said.Kind.NOT_OPEN_FOLDER)));
			return;
		}
		int[] waiting = {paths.size()};
		String[] problem = {null};
		for (ProjectPath path : paths) {
			open.load(path, ProjectStore.UNKNOWN, why -> {
				if (why != null && problem[0] == null) {
					problem[0] = context.getString(R.string.file_cannot_open,
							path.toString(),
							SaidWords.of(context, why));
				}
				if (--waiting[0] == 0) {
					done.done(problem[0]);
				}
			});
		}
		if (paths.isEmpty()) {
			done.done(null);
		}
	}

	@Nullable
	@Override
	public Document document(@NonNull ProjectPath path) {
		return project != null ? project.document(path) : null;
	}

	@Override
	public boolean builtWithoutErrors() {
		OpenProject open = project;
		return open != null && open.running() != null &&
				open.diagnosedNow() && open.errors() == 0;
	}

	@Override
	public void afterBuild(@NonNull FileTexts.Callback<Boolean> done) {
		OpenProject open = project;
		awaited = open != null ? open.generation() : -1;
		afterBuild = open != null ? done : null;
	}

	// And its diagnostics kept.
	void built() {
		OpenProject open = project;
		FileTexts.Callback<Boolean> done = afterBuild;
		if (open == null || done == null) {
			return;
		} else if (open.generation() != awaited) {
			afterBuild = null;
		} else if (open.diagnosedNow()) {
			afterBuild = null;
			done.done(open.errors() == 0);
		}
	}

	@Override
	public void open(@NonNull ProjectPath path, int line, int column,
			@Nullable LookSheet.Origin from) {
		OpenProject open = project;
		ProjectPath left = file;
		Document document = open != null && left != null
				? open.document(left)
				: null;
		if (document == null) {
			return;
		}
		Text text = document.text();
		int caret = document.selection().head();
		// To another file, the row of files and its key lead back.
		if (way != null && (from != null || path.equals(left) &&
				line != text.lineOf(caret) + 1)) {
			way.push(left, path, document, caret, from);
		}
		host.open(path, line, column);
		showWay();
	}

	@Override
	public void look(@NonNull ProjectPath path, int line, int column,
			@Nullable String note, @Nullable LookSheet.Origin from) {
		if (path.equals(file)) {
			open(path, line);
		} else {
			look(new LookSheet.Place(path, line - 1, Math.max(0, line - 1),
					column, null, false, null), note, from);
		}
	}

	// A file that cannot be read is said to be so, and nothing is shown.
	void look(@NonNull LookSheet.Place place, @Nullable String note,
			@Nullable LookSheet.Origin from) {
		coming = new LookSheet.Shown(place, from);
		comingLook = looks + 1;
		comingFiles = host.asked();
		loadToShow(place.path(), problem -> {
			coming = null;
			Document document = document(place.path());
			if (document != null) {
				host.look(place, project, document, note, from);
			} else if (problem != null) {
				host.failed(problem);
			}
		});
	}

	void again(@NonNull LookSheet.Origin from) {
		host.again(from);
	}

	// What is still to be shown over the file, or null.
	@Nullable
	LookSheet.Shown coming() {
		return comingLook == looks && comingFiles == host.asked()
				? coming : null;
	}

	// done runs only if path is still the last asked for, over the same file,
	// and no other file is on its way.
	private void loadToShow(@NonNull ProjectPath path,
			@NonNull FileTexts.Callback<String> done) {
		OpenProject open = project;
		ProjectPath from = file;
		int asked = ++looks;
		int files = host.asked();
		load(List.of(path), problem -> {
			if (asked == looks && files == host.asked() && open == project &&
					Objects.equals(from, file)) {
				done.done(problem);
			}
		});
	}

	// Edit in the sheet: opened only once it can be, so that one that went
	// meanwhile leaves the file shown where it is. Asked for as a whole and
	// not tapped, it opens where the user left it.
	void edit(@NonNull LookSheet.Place place,
			@Nullable LookSheet.Origin from) {
		boolean whole = place.marked() < 0 && place.line() == 0 &&
				place.column() == 0;
		loadToShow(place.path(), problem -> {
			if (problem != null) {
				host.failed(problem);
			} else {
				open(place.path(), whole ? 0 : place.line() + 1,
						place.column(), from);
			}
		});
	}

	// As it ran last. Off the main thread.
	@Nullable
	private Bitmap preview(@NonNull String id, @NonNull ProjectPath path) {
		Previews previews = holds.projects().previews(id);
		Previews.Picture picture = previews != null
				? previews.get(path)
				: null;
		return picture != null
				? PictureSize.decode(picture.png(), size)
				: null;
	}

	// About size pixels small. Off the main thread.
	@Nullable
	private Bitmap image(@NonNull ProjectFiles files,
			@NonNull ProjectPath path) {
		ProjectFiles.Read read = files.read(path, Face.LARGEST);
		if (!(read instanceof ProjectFiles.Content content)) {
			return null;
		}
		byte[] bytes = content.bytes();
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inJustDecodeBounds = true;
		ProjectPicture.decode(bytes, options);
		int sample = 1;
		while (Math.min(options.outWidth, options.outHeight) / sample / 2 >=
				size) {
			sample *= 2;
		}
		options.inJustDecodeBounds = false;
		options.inSampleSize = sample;
		return ProjectPicture.decode(bytes, options);
	}

	private static int last(@NonNull List<OpenProject.Event> events) {
		return events.isEmpty()
				? 0
				: events.get(events.size() - 1).number();
	}
}
