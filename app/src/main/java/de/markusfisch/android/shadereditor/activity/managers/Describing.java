package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.ScreenModel;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.FileLinks;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.markdown.Traced;
import de.markusfisch.android.shadereditor.navigation.Description;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Readme;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.syntax.DocComment;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.tree.ShaderTree;
import de.markusfisch.android.shadereditor.widget.MarkdownView;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.ReadmeSheet;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.WritingSheet;

/**
 * What the open file says of itself, read off the main thread, and the
 * sheet that shows all of it.
 */
final class Describing {
	/** What the screen knows of the open file. */
	record Of(@NonNull Object id, @NonNull ProjectFile file, boolean example,
			@Nullable String listed) {
	}

	interface Host {
		/** Null where no file is open. */
		@Nullable
		Of described();

		/** As a link on a page of the open file does. */
		void openLinked(@NonNull ProjectPath path);

		/** What was written is in the file at path, as of its state. */
		void written(@NonNull ProjectPath path, int state);
	}

	// What was read: line is that of the first comment, from 1.
	private record Read(Object id, Description description, int line,
			@Nullable CommunityShaders.Origin origin) {
	}

	private static final String TITLE = "title";
	private static final String README = "readme";
	private static final String SHEET = "sheet";
	private static final String FILE = "file";

	// A declaration that "#pragma se control" makes adjustable.
	private static final Pattern CONTROL = Pattern.compile(
			"(?m)^[ \\t]*#[ \\t]*pragma[ \\t]+se[ \\t]+control\\b.*\\n" +
					"\\s*(?:\\w+[ \\t]+)+(\\w+)\\s*[=;\\[]");

	private static final ExecutorService READING =
			Executors.newSingleThreadExecutor();

	private final Handler main = new Handler(Looper.getMainLooper());
	private final AppCompatActivity activity;
	private final Host host;
	private final ScreenModel model;
	@Nullable
	private OpenShader.Actions actions;
	// What the writing is in, and whether the screen goes.
	@Nullable
	private WritingSheet writingSheet;
	private boolean gone;
	@Nullable
	private Read read;
	private int asked;
	// What the last read was to run once it is another.
	private Runnable changed = () -> {
	};
	// Which comment each block of the sheet is of.
	private volatile Map<MarkdownRender.Block, Integer> blockOf = Map.of();
	// The sheet shown, on what it was made, and whether it is the README.
	@Nullable
	private ReadmeSheet sheet;
	private String title = "";
	private boolean onReadme;
	// One to show again once there is something to show.
	@Nullable
	private Bundle pending;

	Describing(@NonNull AppCompatActivity activity,
			@NonNull ScreenModel model, @NonNull Host host) {
		this.activity = activity;
		this.model = model;
		this.host = host;
		keepKeyboardFromBehind(model.writing() != null);
	}

	// While something is written, its sheet stands over this window, which
	// is to start no input: made anew, as by a turn, it has the focus before
	// the sheet is back, with no field focused. In landscape the keyboard
	// takes that for one that fills the screen, and hides when the sheet's
	// window shows it.
	private void keepKeyboardFromBehind(boolean writing) {
		Window window = activity.getWindow();
		if (writing) {
			window.addFlags(
					WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
		} else {
			window.clearFlags(
					WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
		}
	}

	void setActions(@NonNull OpenShader.Actions actions) {
		this.actions = actions;
	}

	/** What the open file says of itself, as last read; else null. */
	@Nullable
	Description about() {
		Of of = host.described();
		return of != null && read != null && read.id().equals(of.id())
				? read.description()
				: null;
	}

	/** Whose shader the open file is a copy of, as last read; else null. */
	@Nullable
	CommunityShaders.Origin origin() {
		Of of = host.described();
		return of != null && read != null && read.id().equals(of.id())
				? read.origin()
				: null;
	}

	/** Read it again; changed runs once it is another. */
	void read(@NonNull Runnable changed) {
		this.changed = changed;
		int ask = ++asked;
		Of of = host.described();
		if (of == null) {
			return;
		}
		// What showed is of one file and never comes at another.
		if (pending != null &&
				!of.id().toString().equals(pending.getString(FILE))) {
			pending = null;
		}
		ProjectFile file = of.file();
		ProjectPath path = file.getPath();
		// Another file came over what was written: keep it and close.
		Writing writing = model.writing();
		if (writing != null && !writing.id.equals(of.id())) {
			end();
			if (writingSheet != null) {
				writingSheet.dismiss();
				writingSheet = null;
			}
		}
		Document document = file.getProject().document(path);
		if (document == null || file.getProject().language(path) !=
				ShaderLanguage.GLSL) {
			return;
		}
		Text text = document.text();
		ProjectStore files = file.getProject().files();
		ProjectFiles edited = file.getProject().edited();
		String main = file.isSingle() ? null
				: path.equals(ProjectManifest.MAIN) ? ""
				: Kept.of(file.getProject().id()).folder(path.toString());
		String beside = file.isSingle() ? null : path.getFolder();
		READING.execute(() -> {
			Read next = readAll(of, text, files, edited, main, beside);
			this.main.post(() -> {
				if (ask != asked || activity.isDestroyed()) {
					return;
				}
				if (!next.equals(read)) {
					read = next;
					changed.run();
					reload();
				}
				showPending();
				Writing left = model.writing();
				if (left != null && writingSheet == null) {
					open(left);
				}
			});
		});
	}

	private static Read readAll(Of of, Text text, ProjectStore files,
			ProjectFiles edited, String folder, String beside) {
		String source = text.toString();
		List<String> comments = new ArrayList<>();
		int line = 0;
		for (int[] range : GlslKnowledge.descriptions(
				ShaderTree.read(source), source)) {
			if (comments.isEmpty()) {
				line = text.lineOf(range[0]) + 1;
			}
			comments.add(source.substring(range[0], range[1]));
		}
		List<String> names = beside != null ? names(files, beside)
				: List.of();
		CommunityShaders.Origin origin = null;
		for (CommunityShaders.Origin one : CommunityShaders.origins(files,
				beside, names).values()) {
			origin = origin == null ? one : origin;
		}
		String readme = null;
		String said = null;
		if (folder != null) {
			List<String> readmes = Readme.of(folder.equals(beside) ? names
					: names(files, folder), Locale.getDefault());
			if (!readmes.isEmpty()) {
				readme = readmes.get(0);
				said = head(files, edited, folder, readme);
			}
		}
		return new Read(of.id(), Description.of(comments,
				said != null ? readme : null, said,
				folder != null && of.example()
						? ownLine(files, edited, folder) : null,
				of.listed()), line, origin);
	}

	// The line the README beside an example's folder gives it in the
	// reader's language.
	@Nullable
	private static String ownLine(ProjectStore files, ProjectFiles edited,
			String folder) {
		int slash = folder.lastIndexOf('/');
		if (slash < 0) {
			return null;
		}
		String parent = folder.substring(0, slash);
		String name = folder.substring(slash + 1);
		List<String> readmes = Readme.of(names(files, parent),
				Locale.getDefault());
		if (readmes.isEmpty() || Readme.isPlain(readmes.get(0))) {
			return null;
		}
		String text = head(files, edited, parent, readmes.get(0));
		if (text != null) {
			for (Readme.Linked entry : Readme.linked(text, Set.of(name))) {
				return entry.line();
			}
		}
		return null;
	}

	private static List<String> names(ProjectStore files, String folder) {
		List<String> names = new ArrayList<>();
		if (files.list(folder.isEmpty() ? null : ProjectPath.of(folder))
				instanceof ProjectStore.Entries entries) {
			for (ProjectStore.Entry entry : entries.entries()) {
				if (!entry.folder()) {
					names.add(entry.name());
				}
			}
		}
		return names;
	}

	@Nullable
	private static String head(ProjectStore files, ProjectFiles edited,
			String folder, String name) {
		byte[] bytes = start(files, edited, ProjectPath.of(folder.isEmpty()
				? name
				: folder + "/" + name), Readme.HEAD);
		return bytes != null
				? new String(bytes, StandardCharsets.UTF_8)
				: null;
	}

	// The first bytes of the file as the editor has it; of one too large
	// for that, as stored.
	@Nullable
	private static byte[] start(ProjectStore files, ProjectFiles edited,
			ProjectPath path, int count) {
		byte[] head = edited.head(path, count);
		return head != null ? head : files.head(path, count);
	}

	/** Show all of what the open file says, title on top. */
	void show(@NonNull String title) {
		Description description = about();
		if (description != null) {
			this.title = title;
			// Only a README's intro: all of it is the README.
			showSheet(description.comments().isEmpty() &&
					description.readme() != null, null);
		}
	}

	// shown is what was saved of it, null for a new one.
	private void showSheet(boolean readme, @Nullable Bundle shown) {
		Of of = host.described();
		Description description = about();
		if (of == null || description == null ||
				readme && description.readme() == null) {
			return;
		}
		ProjectPath file = HalfUpdate.place(of.file().getPath());
		ProjectPath beside = readme ? beside(file, description.readme())
				: file;
		boolean toCode = !readme && !description.comments().isEmpty();
		onReadme = readme;
		sheet = new ReadmeSheet(activity,
				readme ? beside.getFileName() : title,
				readme ? activity.getString(R.string.open_as_text)
						: toCode
						? activity.getString(R.string.description_in_code)
						: null,
				beside, content(of, description, beside, readme),
				files(of, description), () -> {
			int line = read != null ? read.line() : 0;
			leave(() -> {
				if (readme) {
					host.openLinked(beside);
				} else if (actions != null) {
					actions.goToLine(line);
				}
			});
		});
		if (!readme) {
			sheet.wrapName();
		}
		if (!of.file().isReadOnly() && (readme || toCode)) {
			sheet.setOnWords(activity.getString(R.string.description_change),
					(block, at) -> {
				if (readme) {
					writeReadme(beside, at);
				} else {
					Integer index = blockOf.get(block);
					if (index != null) {
						writeTapped(index, at);
					}
				}
			});
		}
		if (shown == null) {
			sheet.show();
		} else {
			// Saved only over a turn or a process that ended.
			sheet.standAtOnce();
			sheet.restore(shown);
		}
	}

	/** Whether the open file is one to describe. */
	boolean offersDescribing() {
		Of of = host.described();
		return of != null && !of.file().isReadOnly() &&
				of.file().getProject().language(of.file().getPath()) ==
						ShaderLanguage.GLSL;
	}

	/** Whether it is, and it was read what it says. */
	boolean canDescribe() {
		Of of = host.described();
		return offersDescribing() && read != null && of != null &&
				read.id().equals(of.id());
	}

	/**
	 * Whether the file read last has a description: until the open one is
	 * read, what was offered before stays.
	 */
	boolean wasDescribed() {
		return read != null && read.description() != null &&
				!read.description().comments().isEmpty();
	}

	/**
	 * Write the open file's description, title on top: of several the
	 * reader picks one in the sheet that shows them.
	 */
	void change(@NonNull String title) {
		this.title = title;
		Document document = document();
		if (document == null) {
			return;
		}
		// Of the text as it is now; what was read may be of one before.
		int comments = Writing.ranges(document.text().toString()).size();
		if (comments > 1) {
			showSheet(false, null);
		} else {
			write(comments - 1, -1);
		}
	}

	// Of the open file, while it is in memory.
	@Nullable
	private Document document() {
		Of of = host.described();
		return of == null ? null : of.file().getProject()
				.document(of.file().getPath());
	}

	// Write the comment tapped in the sheet, wherever the text has it now.
	private void writeTapped(int index, int offset) {
		Description description = about();
		Document document = document();
		if (description == null || document == null ||
				index >= description.comments().size()) {
			return;
		}
		String text = document.text().toString();
		// One too long to be read whole is known by its start.
		String comment = description.comments().get(index);
		List<int[]> ranges = Writing.ranges(text);
		int at = -1;
		for (int i = 0; i < ranges.size(); ++i) {
			if ((at < 0 || i <= index) && text.startsWith(comment,
					ranges.get(i)[0])) {
				at = i;
			}
		}
		if (at >= 0) {
			write(at, offset);
		}
	}

	private void write(int index, int offset) {
		Of of = host.described();
		if (of == null) {
			return;
		}
		OpenProject project = of.file().getProject();
		ProjectPath path = of.file().getPath();
		Document document = project.document(path);
		if (document != null) {
			start(Writing.comment(of.id(), project, path, title,
					document.text().toString(), index, offset));
		}
	}

	private void writeReadme(ProjectPath path, int offset) {
		Of of = host.described();
		if (of == null) {
			return;
		}
		OpenProject project = of.file().getProject();
		project.load(path, ProjectStore.UNKNOWN, problem -> {
			Document document = project.document(path);
			// No sheet would show over another file, which may have come
			// while this one was read.
			Of now = host.described();
			if (activity.isDestroyed() || model.writing() != null ||
					now == null || !now.id().equals(of.id())) {
				return;
			} else if (problem != null || document == null) {
				if (problem != null) {
					Message.show(activity, SaidWords.of(activity, problem));
				}
				return;
			}
			String text = document.text().toString();
			start(Writing.readme(of.id(), project, path, path.getFileName(),
					text, offset < 0 || !text.startsWith("\uFEFF")
							? offset : offset + 1));
		});
	}

	private void start(Writing writing) {
		if (model.writing() == null) {
			model.setWriting(writing);
			keepKeyboardFromBehind(true);
			open(writing);
		}
	}

	private void open(Writing writing) {
		Of of = host.described();
		if (of == null || !writing.id.equals(of.id())) {
			return;
		}
		Document source = writing.project.document(of.file().getPath());
		WritingSheet shown = new WritingSheet(activity, writing.title,
				writing.markdown, source != null
						? controls(source.text().toString())
						: List.of(),
				() -> closed(writing));
		writingSheet = shown;
		offerFiles(shown, writing, of.file());
		shown.show(writing.keyboard);
	}

	private static List<String> controls(String source) {
		List<String> names = new ArrayList<>();
		Matcher matcher = CONTROL.matcher(source);
		while (matcher.find()) {
			names.add(matcher.group(1));
		}
		return names;
	}

	// The other files of the folder, which a link can lead to.
	private void offerFiles(WritingSheet shown, Writing writing,
			ProjectFile file) {
		// Shaders at the top of a root are not each other's files.
		if (file.isSingle() || writing.path.getFolder().isEmpty()) {
			return;
		}
		ProjectStore files = writing.project.files();
		String folder = HalfUpdate.place(writing.path).getFolder();
		String self = writing.path.getFileName();
		READING.execute(() -> {
			List<String> names = new ArrayList<>();
			if (files.list(folder.isEmpty()
					? null : ProjectPath.of(folder))
					instanceof ProjectStore.Entries entries) {
				for (ProjectStore.Entry entry : entries.entries()) {
					String name = entry.name();
					if (!entry.folder() && FileLinks.isTarget(name, self)) {
						names.add(name);
					}
				}
			}
			Collections.sort(names);
			main.post(() -> shown.offerFiles(names));
		});
	}

	private void closed(Writing writing) {
		if (gone || model.writing() != writing) {
			return;
		}
		writing.done();
		end();
		writingSheet = null;
		// A README is not the open file, whose changes are read by
		// themselves: the sheet that shows it and the line under the name.
		if (writing.whole) {
			reload();
			read(changed);
		}
	}

	/** The screen is left: the keyboard may be gone by the time it goes. */
	void pause() {
		Writing writing = model.writing();
		if (writing != null && writingSheet != null) {
			writing.keyboard = writingSheet.hasKeyboard();
		}
	}

	// What is written is kept a last time.
	private void end() {
		Writing writing = model.writing();
		if (writing != null) {
			keep();
			writing.end();
			model.setWriting(null);
			keepKeyboardFromBehind(false);
		}
	}

	/** Put what is being written into its file. */
	void keep() {
		Writing writing = model.writing();
		if (writing == null) {
			return;
		}
		Writing.Kept kept = writing.keep();
		if (kept != Writing.Kept.NOTHING) {
			host.written(writing.path, writing.state());
		}
		if (kept == Writing.Kept.BESIDE) {
			Message.show(activity, writing.path.getFileName().endsWith(".md")
					? R.string.readme_beside
					: R.string.description_beside);
		}
	}

	// The sheet of the bar makes way for what shows next.
	private void leave(Runnable shows) {
		if (actions != null) {
			actions.closeSheet();
			actions.overCode(shows);
		}
	}

	private static ProjectPath beside(ProjectPath file, String name) {
		return ProjectPath.of(file.getFolder().isEmpty()
				? name
				: file.getFolder() + "/" + name);
	}

	private MarkdownView.Source content(Of of, Description description,
			ProjectPath file, boolean readme) {
		if (readme) {
			ProjectStore files = of.file().getProject().files();
			ProjectFiles edited = of.file().getProject().edited();
			return () -> {
				byte[] bytes = start(files, edited, file,
						MarkdownRender.HEAD + 1);
				if (bytes == null) {
					throw new IOException(file.toString());
				}
				// As the document counts its characters.
				return MarkdownRender.read(new String(bytes,
						StandardCharsets.UTF_8).replace("\r\n", "\n")
						.getBytes(StandardCharsets.UTF_8), file);
			};
		}
		String link = description.readme() != null
				? "[" + activity.getString(R.string.nav_read_readme) + "](" +
						description.readme() + ")"
				: null;
		return () -> {
			List<MarkdownRender.Block> blocks = new ArrayList<>();
			Map<MarkdownRender.Block, Integer> comments = new IdentityHashMap<>();
			int index = 0;
			for (String comment : description.comments()) {
				for (MarkdownRender.Block block :
						DocComment.blocks(comment, file)) {
					comments.put(block, index);
					blocks.add(block);
				}
				++index;
			}
			blockOf = comments;
			if (description.comments().isEmpty()) {
				// The sentence of a list is no Markdown.
				String line = description.line();
				blocks.add(new MarkdownRender.Block(
						MarkdownRender.Kind.PARAGRAPH, 0, "",
						new MarkdownRender.Text(line, new ArrayList<>(),
								Traced.of(line)), null, null));
			}
			if (link != null) {
				blocks.addAll(MarkdownRender.blocks(link, file));
			}
			return new MarkdownRender.Page(blocks, description.cut());
		};
	}

	private MarkdownView.Files files(Of of, Description description) {
		ProjectStore files = of.file().getProject().files();
		return new MarkdownView.Files() {
			@Override
			public byte[] read(@NonNull String path, int limit)
					throws IOException {
				// A picture larger than limit is not read in part.
				if (files.read(ProjectPath.parse(path).value(), limit)
						instanceof ProjectFiles.Content content) {
					return content.bytes();
				}
				throw new IOException(path);
			}

			@Override
			public void open(@NonNull String path) {
				ProjectPath at = ProjectPath.parse(path).value();
				if (!onReadme && description.readme() != null &&
						at.equals(beside(of.file().getPath(),
								description.readme()))) {
					showSheet(true, null);
				} else {
					leave(() -> host.openLinked(at));
				}
			}
		};
	}

	// What shows is what the file says now; gone with what it said.
	private void reload() {
		if (sheet == null || !sheet.isShowing()) {
			return;
		}
		Of of = host.described();
		Description description = about();
		if (of == null || description == null ||
				onReadme && description.readme() == null) {
			sheet.dismiss();
			return;
		}
		ProjectPath file = HalfUpdate.place(of.file().getPath());
		if (onReadme) {
			file = beside(file, description.readme());
		}
		sheet.load(content(of, description, file, onReadme));
	}

	/** What shows the sheet again; null where none shows. */
	@Nullable
	Bundle save() {
		Bundle state = sheet != null ? sheet.save() : null;
		if (state == null) {
			return pending;
		}
		Bundle all = new Bundle();
		all.putString(TITLE, title);
		Of of = host.described();
		all.putString(FILE, of != null ? of.id().toString() : null);
		all.putBoolean(README, onReadme);
		all.putBundle(SHEET, state);
		return all;
	}

	void restore(@Nullable Bundle state) {
		pending = state;
	}

	private void showPending() {
		Bundle state = pending;
		if (state == null) {
			return;
		}
		pending = null;
		// Only over the page it showed over, which a turn keeps open and
		// the end of the process does not.
		if (about() == null || actions == null || !actions.isSheetOpen()) {
			return;
		}
		title = Objects.requireNonNull(state.getString(TITLE));
		showSheet(state.getBoolean(README), state.getBundle(SHEET));
	}

	/** The screen goes: no window is left behind. */
	void close() {
		++asked;
		gone = true;
		if (sheet != null) {
			sheet.dismiss();
		}
		if (writingSheet != null) {
			writingSheet.dismiss();
		}
	}
}
