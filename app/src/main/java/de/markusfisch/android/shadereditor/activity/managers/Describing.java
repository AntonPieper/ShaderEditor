package de.markusfisch.android.shadereditor.activity.managers;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.markdown.Traced;
import de.markusfisch.android.shadereditor.navigation.Description;
import de.markusfisch.android.shadereditor.navigation.Readme;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.syntax.DocComment;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.tree.ShaderTree;
import de.markusfisch.android.shadereditor.widget.MarkdownView;
import de.markusfisch.android.shadereditor.widget.ReadmeSheet;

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
	}

	// What was read: line is that of the first comment, from 1.
	private record Read(Object id, Description description, int line) {
	}

	private static final String TITLE = "title";
	private static final String README = "readme";
	private static final String SHEET = "sheet";
	private static final String FILE = "file";

	private static final ExecutorService READING =
			Executors.newSingleThreadExecutor();

	private final Handler main = new Handler(Looper.getMainLooper());
	private final AppCompatActivity activity;
	private final Host host;
	@Nullable
	private OpenShader.Actions actions;
	@Nullable
	private Read read;
	private int asked;
	// The sheet shown, on what it was made, and whether it is the README.
	@Nullable
	private ReadmeSheet sheet;
	private String title = "";
	private boolean onReadme;
	// One to show again once there is something to show.
	@Nullable
	private Bundle pending;

	Describing(@NonNull AppCompatActivity activity, @NonNull Host host) {
		this.activity = activity;
		this.host = host;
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

	/** Read it again; changed runs once it is another. */
	void read(@NonNull Runnable changed) {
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
		Document document = file.getProject().document(path);
		if (document == null || ShaderLanguage.of(path.getFileName()) !=
				ShaderLanguage.GLSL) {
			return;
		}
		Text text = document.text();
		ProjectStore files = file.getProject().files();
		ProjectFiles edited = file.getProject().edited();
		boolean main = !file.isSingle() &&
				path.getFileName().equals("main.frag");
		READING.execute(() -> {
			Read next = readAll(of, text, files, edited, path, main);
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
			});
		});
	}

	private static Read readAll(Of of, Text text, ProjectStore files,
			ProjectFiles edited, ProjectPath path, boolean main) {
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
		String folder = path.getFolder();
		String readme = null;
		String said = null;
		if (main) {
			List<String> readmes = readmes(files, folder);
			if (!readmes.isEmpty()) {
				readme = readmes.get(0);
				said = head(files, edited, folder, readme);
			}
		}
		return new Read(of.id(), Description.of(comments,
				said != null ? readme : null, said,
				main && of.example()
						? ownLine(files, edited, folder) : null,
				of.listed()), line);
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
		List<String> readmes = readmes(files, parent);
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

	private static List<String> readmes(ProjectStore files, String folder) {
		List<String> names = new ArrayList<>();
		if (files.list(folder.isEmpty() ? null : ProjectPath.of(folder))
				instanceof ProjectStore.Entries entries) {
			for (ProjectStore.Entry entry : entries.entries()) {
				if (!entry.folder()) {
					names.add(entry.name());
				}
			}
		}
		return Readme.of(names, Locale.getDefault());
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
					description.readme() != null);
		}
	}

	private void showSheet(boolean readme) {
		Of of = host.described();
		Description description = about();
		if (of == null || description == null ||
				readme && description.readme() == null) {
			return;
		}
		ProjectPath file = of.file().getPath();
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
		sheet.show();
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
				return MarkdownRender.read(bytes, file);
			};
		}
		String link = description.readme() != null
				? "[" + activity.getString(R.string.nav_read_readme) + "](" +
						description.readme() + ")"
				: null;
		return () -> {
			List<MarkdownRender.Block> blocks = new ArrayList<>();
			for (String comment : description.comments()) {
				blocks.addAll(DocComment.blocks(comment, file));
			}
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
					showSheet(true);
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
		ProjectPath file = of.file().getPath();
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
		showSheet(state.getBoolean(README));
		Bundle shown = state.getBundle(SHEET);
		if (sheet != null && shown != null) {
			sheet.restore(shown);
		}
	}

	/** The screen goes: no window is left behind. */
	void close() {
		++asked;
		if (sheet != null) {
			sheet.dismiss();
		}
	}
}
