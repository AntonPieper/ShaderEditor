package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.navigation.Contents;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.SafProjectFiles;

/**
 * What goes on below Last opened for the shader that is open: more by its
 * author, or more of its folder, then the newest of Community. All of it
 * is on the phone already; the site is not asked. Main thread.
 */
final class MoreShaders {
	private static final int MOST = 12;
	private static final int LARGE = 6;
	private static final int FEWEST = 2;
	// More than the note of who made a copy has.
	private static final int NOTE = 4096;

	// What the folders say: what Community knows a copy by, and the
	// shaders beside the open one in the folder named in.
	private record Around(@Nullable String made, @NonNull String in,
			@NonNull List<SheetMore.Tile> beside) {
	}

	private final Context context;
	private final Projects projects;
	private final NavigationDrawer drawer;
	private final Runnable openDrawer;
	private final Handler handler = new Handler(Looper.getMainLooper());

	/** openDrawer opens it, over the code also from Full screen. */
	MoreShaders(@NonNull Context context, @NonNull Projects projects,
			@NonNull NavigationDrawer drawer, @NonNull Runnable openDrawer) {
		this.context = context;
		this.projects = projects;
		this.drawer = drawer;
		this.openDrawer = openDrawer;
	}

	/** Tell the sections for file; seen are the tiles above them. */
	void read(@Nullable ProjectFile file, @NonNull List<Projects.Seen> seen,
			@NonNull Consumer<List<SheetMore.Section>> told) {
		String made = file != null ? file.getProject().madeAs() : null;
		if (file == null || file.isSingle() || made != null) {
			withOthers(new Around(made, "", List.of()), null, seen, told);
			return;
		}
		OpenProject project = file.getProject();
		ProjectPath path = file.getPath();
		boolean byName = !ShaderEditorApp.preferences
				.sortByLastModification();
		FolderSource.LOOKS.execute(() -> {
			Around around = around(project, path, byName, seen);
			handler.post(() -> withOthers(around, project, seen, told));
		});
	}

	// Off the main thread.
	@NonNull
	private Around around(@NonNull OpenProject project,
			@NonNull ProjectPath open, boolean byName,
			@NonNull List<Projects.Seen> seen) {
		String key = project.id();
		boolean library = projects.isLibrary(key);
		String in = open.getFolder();
		Contents contents = contents(project, in);
		if (!in.isEmpty() && contents.isShader(in)) {
			// It is that shader, or a part of it.
			in = parent(in);
			contents = contents(project, in);
		}
		List<SheetMore.Tile> beside = new ArrayList<>();
		if (!in.isEmpty() || !library) {
			Set<String> but = new HashSet<>();
			but.add(open.toString());
			but.add(open.getFolder() + "/" + ProjectManifest.MAIN);
			for (Projects.Seen one : seen) {
				if (one.id().equals(key)) {
					but.add(one.path().toString());
				}
			}
			Previews previews = projects.previews(key);
			for (Contents.Entry entry : contents.shadersIn(in, byName)) {
				if (beside.size() == MOST) {
					break;
				} else if (!but.contains(entry.path())) {
					beside.add(tile(key, entry, previews));
				}
			}
		}
		return new Around(library ? madeAs(project, open) : null, in, beside);
	}

	// The folder at path and what lies directly in its folders, where a
	// main.frag makes one a shader: those are not looked into through a
	// provider of the system, which can be slow.
	@NonNull
	private static Contents contents(@NonNull OpenProject project,
			@NonNull String path) {
		List<OpenProject.Item> items = new ArrayList<>();
		for (OpenProject.Item item : listed(project, path)) {
			items.add(item);
			if (item.folder() &&
					!(project.files() instanceof SafProjectFiles)) {
				items.addAll(listed(project, item.path().toString()));
			}
		}
		return new Contents(path, items);
	}

	@NonNull
	private static List<OpenProject.Item> listed(
			@NonNull OpenProject project, @NonNull String path) {
		List<OpenProject.Item> listed = new ArrayList<>();
		for (OpenProject.Item item : project.list(path.isEmpty()
				? null : ProjectPath.of(path)).items()) {
			if (!item.path().getFileName().startsWith(".")) {
				listed.add(item);
			}
		}
		return listed;
	}

	// A copy keeps who made it in a note at the top of its own folder.
	@Nullable
	private static String madeAs(@NonNull OpenProject project,
			@NonNull ProjectPath open) {
		for (String in = open.getFolder(); !in.isEmpty(); in = parent(in)) {
			byte[] note = project.files().head(ProjectPath.of(in + "/" +
					CommunityShaders.ABOUT), NOTE);
			if (note != null) {
				return CommunityShaders.madeAs(new String(note,
						StandardCharsets.UTF_8));
			}
		}
		return null;
	}

	@NonNull
	private static String parent(@NonNull String path) {
		return path.substring(0, Math.max(0, path.lastIndexOf('/')));
	}

	private void withOthers(@NonNull Around around,
			@Nullable OpenProject project, @NonNull List<Projects.Seen> seen,
			@NonNull Consumer<List<SheetMore.Section>> told) {
		OtherShaders others = drawer.others();
		if (others == null) {
			told.accept(sections(around, project, seen, null));
		} else {
			// What is stored of the list, which asks the site for nothing.
			others.read(() -> told.accept(
					sections(around, project, seen, others)));
		}
	}

	@NonNull
	private List<SheetMore.Section> sections(@NonNull Around around,
			@Nullable OpenProject project, @NonNull List<Projects.Seen> seen,
			@Nullable OtherShaders others) {
		List<SheetMore.Section> sections = new ArrayList<>();
		Set<String> but = new HashSet<>();
		for (Projects.Seen one : seen) {
			if (one.made() != null) {
				but.add(one.made());
			}
		}
		if (around.made() != null) {
			but.add(around.made());
		}
		List<Index.Shader> by = List.of();
		if (others != null && around.made() != null) {
			String author = others.author(around.made());
			by = others.newest(MOST, author, but);
			if (by.size() >= FEWEST) {
				List<SheetMore.Tile> tiles = new ArrayList<>();
				for (Index.Shader shader : by) {
					but.add(shader.id());
					tiles.add(new Other(others, shader, null));
				}
				sections.add(new SheetMore.Section(context.getString(
						R.string.sheet_more_by, author), false, tiles, () -> {
					drawer.showAuthor(author);
					openDrawer.run();
				}));
			}
		}
		if (by.size() < FEWEST && project != null &&
				around.beside().size() >= FEWEST) {
			Level level = around.in().isEmpty()
					? Level.root(project.id())
					: Level.folder(project.id(), around.in());
			sections.add(new SheetMore.Section(context.getString(
					R.string.sheet_more_in, name(project, around.in())),
					false, around.beside(), () -> {
				drawer.showLevel(level);
				openDrawer.run();
			}));
		}
		if (others != null && others.isConnected()) {
			List<SheetMore.Tile> tiles = new ArrayList<>();
			for (Index.Shader shader : others.newest(LARGE, null, but)) {
				tiles.add(new Other(others, shader, context.getString(
						R.string.nav_by, shader.author())));
			}
			if (!tiles.isEmpty()) {
				sections.add(new SheetMore.Section(context.getString(
						R.string.nav_explore), true, tiles, () -> {
					drawer.showExamples();
					openDrawer.run();
				}));
			}
		}
		return sections;
	}

	// As the drawer calls the folder.
	@NonNull
	private static String name(@NonNull OpenProject project,
			@NonNull String in) {
		if (in.isEmpty()) {
			return String.valueOf(project.name());
		}
		String called = Kept.of(project.id()).called.get(in);
		return called != null ? called : in.substring(in.lastIndexOf('/') + 1);
	}

	// A shader of the same folder. Its picture is decoded here, off the
	// main thread.
	@NonNull
	private SheetMore.Tile tile(@NonNull String key,
			@NonNull Contents.Entry entry, @Nullable Previews previews) {
		ProjectPath path = ProjectPath.of(entry.path());
		Previews.Picture kept = previews != null ? previews.get(path) : null;
		Bitmap picture = kept != null ? BitmapFactory.decodeByteArray(
				kept.png(), 0, kept.png().length) : null;
		return new SheetMore.Tile() {
			@NonNull
			@Override
			public String name() {
				return entry.name();
			}

			@Nullable
			@Override
			public String by() {
				return null;
			}

			@Nullable
			@Override
			public Bitmap picture() {
				return picture;
			}

			@Override
			public void want(@NonNull Runnable ready, boolean stored) {
				// It never ran: there is none.
			}

			@Override
			public void unwant() {
			}

			@Override
			public void open() {
				drawer.openFile(key, path, null);
			}
		};
	}

	// A shader of Community, whose pictures are those Explore shows.
	private final class Other implements SheetMore.Tile {
		private final OtherShaders others;
		private final Index.Shader shader;
		private final Row row;
		@Nullable
		private final String by;

		private Other(@NonNull OtherShaders others,
				@NonNull Index.Shader shader, @Nullable String by) {
			this.others = others;
			this.shader = shader;
			this.by = by;
			row = others.row(shader.id());
		}

		@NonNull
		@Override
		public String name() {
			return shader.name();
		}

		@Nullable
		@Override
		public String by() {
			return by;
		}

		@Nullable
		@Override
		public Bitmap picture() {
			return others.image(row);
		}

		@Override
		public void want(@NonNull Runnable ready, boolean stored) {
			others.want(row, ready, stored);
		}

		@Override
		public void unwant() {
			others.unwant(row);
		}

		@Override
		public void open() {
			drawer.openOther(shader.id());
		}
	}
}
