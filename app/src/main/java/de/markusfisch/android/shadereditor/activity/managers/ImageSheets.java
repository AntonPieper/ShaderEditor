package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.editor.ShaderInputs;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.ImageSheet;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * The sheet of an image of a folder: what it looks like, whether the
 * shader that runs now uses it (only that one: which other shaders
 * read it is not known without reading them all), and what can be
 * done with it. Add to shader is offered only where
 * {@link InsertTexture#offer} says so, and Rename and Delete where its
 * folder can be changed; else one sentence says why. Call it on the
 * main thread.
 */
final class ImageSheets {
	/** What the editor has, as far as an image sheet asks. */
	interface Editor {
		/**
		 * The file in the editor when it is of the folder or single file
		 * opened before with key, else null.
		 */
		@Nullable
		InsertTexture.Target edited(@NonNull String key);

		/**
		 * Add statement to the text in the editor as one step to undo,
		 * and put the caret on the sampler name it declares.
		 */
		void insertTexture(@NonNull String statement, @NonNull String name);

		/**
		 * The sampler of the file in the editor that reads image, the
		 * first if several do; null where its input cannot be replaced.
		 */
		@Nullable
		String replaceable(@NonNull ProjectPath image);

		/** Opens Add to shader for sampler. */
		void replace(@NonNull String sampler);
	}

	/** Reads the image for its sheet, until the sheet goes. */
	interface Reader {
		void large(@NonNull OpenProject project, @NonNull ProjectPath path,
				@NonNull ImageSheet sheet);
	}

	/** Deletes a file as its menu does, which a turn does not drop. */
	interface Deletes {
		void delete(@NonNull String key, @NonNull OpenProject project,
				@NonNull ProjectPath path);
	}

	private final AppCompatActivity activity;
	private final Editor editor;
	private final FolderActions actions;
	private final Deletes deletes;
	private final Runnable inserted;
	@Nullable
	private ImageSheet sheet;

	/** @param inserted called after the lines were added: closes. */
	ImageSheets(@NonNull AppCompatActivity activity, @NonNull Editor editor,
			@NonNull FolderActions actions, @NonNull Deletes deletes,
			@NonNull Runnable inserted) {
		this.activity = activity;
		this.editor = editor;
		this.actions = actions;
		this.deletes = deletes;
		this.inserted = inserted;
	}

	/**
	 * Show the image of row, a file of source whose key is its path
	 * from the root, listed in level, where running runs and uses used.
	 *
	 * @param reader reads the image for the sheet
	 */
	void show(@NonNull FolderSource source, @NonNull Level level,
			@NonNull Row row, @Nullable Item.Place running,
			@NonNull Set<Item.Place> used, @NonNull Reader reader) {
		OpenProject project = source.project();
		var parsed = ProjectPath.parse(row.key());
		if (project == null || !parsed.isSuccess()) {
			return;
		}
		ProjectPath path = parsed.value();
		String key = source.key();
		// The file, wherever it is shown: in its folder, or from the
		// passes sheet, which shows files of other folders.
		Item.Place place = Item.Place.file(key, row.key());
		String where = source.title(place.level());
		InsertTexture.Target edited = editor.edited(key);
		InsertTexture.Offer offer = InsertTexture.offer(edited, path);
		if (namesRunning(running, used, place, offer, edited)) {
			String runs = running.key();
			where += " · " + activity.getString(R.string.nav_used_by,
					runs.substring(runs.lastIndexOf('/') + 1));
		}
		InsertTexture.Lines lines = offer == InsertTexture.Offer.OFFERED
				? InsertTexture.of(edited.text().toString(), edited.place().toString(),
						path.toString())
				: null;
		String sampler = offer == InsertTexture.Offer.READS_ALREADY
				? editor.replaceable(path)
				: null;
		String says = switch (offer) {
			case OFFERED -> lines.statement();
			case NO_SHADER_HERE -> activity.getString(
					R.string.nav_insert_where);
			case NOT_A_SHADER -> activity.getString(
					R.string.nav_insert_not_shader,
					edited.path().getFileName());
			case READS_ALREADY -> sampler != null
					? activity.getString(R.string.nav_replace_picks, sampler,
							edited.path().getFileName())
					: activity.getString(R.string.nav_insert_reads_already,
							edited.path().getFileName());
			// Not when the sheet opens: then the file is the one shown.
			case ANOTHER_FILE -> activity.getString(
					R.string.nav_insert_where);
		};
		// Where Rename and Delete are not offered, why: its folder
		// cannot be changed, or was not read yet, as for a file shown
		// from the passes sheet.
		String noChanges = row.actions().contains(Row.Action.RENAME)
				? null
				: source.isReadOnly()
				? activity.getString(R.string.nav_image_read_only)
				: activity.getString(R.string.nav_image_open_folder,
						source.title(place.level()));
		dismiss();
		ImageSheet shown = new ImageSheet(activity, row.name(), where,
				sampler != null,
				lines != null ? edited.path().getFileName() : null, says,
				noChanges, new ImageSheet.Listener() {
					@Override
					public void onInsert() {
						if (sampler != null) {
							editor.replace(sampler);
							inserted.run();
						} else {
							insert(project, key, edited, path);
						}
					}

					@Override
					public void onRename() {
						actions.act(source, level, row, Row.Action.RENAME);
					}

					@Override
					public void onDelete() {
						deletes.delete(key, project, path);
					}
				});
		sheet = shown;
		shown.show();
		reader.large(project, path, shown);
	}

	// Into the file shown once it is known what path reads, by the rule
	// for its text then: the editor may show another file than edited,
	// as after an import.
	private void insert(@NonNull OpenProject project, @NonNull String key,
			@NonNull InsertTexture.Target edited, @NonNull ProjectPath path) {
		ShaderInputs inputs = ShaderInputs.of(project);
		FolderSource.LOOKS.execute(() -> {
			Boolean previous = inputs.reads(path, edited.place());
			byte[] head = project.files().head(path, ImageFaces.HEAD);
			activity.runOnUiThread(() -> {
				if (activity.isDestroyed()) {
					return;
				}
				InsertTexture.Target now = editor.edited(key);
				InsertTexture.Offer still = InsertTexture.atInsert(edited,
						now, path);
				if (still != InsertTexture.Offer.OFFERED) {
					Message.show(activity, still ==
							InsertTexture.Offer.ANOTHER_FILE
							? activity.getString(
									R.string.nav_insert_another_file)
							: activity.getString(R.string.nav_insert_not_now,
									now.path().getFileName()));
					return;
				}
				if (previous == null) {
					Message.show(activity, activity.getString(
							R.string.names_too_large_in, path));
					return;
				}
				InsertTexture.Lines added = InsertTexture.of(now.text().toString(),
						now.place().toString(), path.toString(), previous)
						.reading(head);
				editor.insertTexture(added.statement(), added.name());
				inserted.run();
			});
		});
	}

	/**
	 * Whether the sheet says under its title that the shader that runs
	 * uses the image: when it does, and not when the box says the same
	 * of the same file, the one in the editor, where the button would be.
	 */
	static boolean namesRunning(@Nullable Item.Place running,
			@NonNull Set<Item.Place> used, @NonNull Item.Place place,
			@NonNull InsertTexture.Offer offer,
			@Nullable InsertTexture.Target edited) {
		return running != null && (used.contains(place) ||
				place.equals(running)) &&
				!(offer == InsertTexture.Offer.READS_ALREADY &&
						edited != null &&
						edited.place().toString().equals(running.key()));
	}

	/** The image's info line, as the sheet shows it. */
	@NonNull
	String info(@NonNull ImageFaces.Large large) {
		return large.bytes() < 0
				? activity.getString(R.string.nav_image_size, large.format(),
						large.width(), large.height())
				: activity.getString(R.string.nav_image_info, large.width(),
						large.height(), large.format(),
						SizeWords.of(activity, large.bytes()));
	}

	void dismiss() {
		if (sheet != null) {
			sheet.dismiss();
			sheet = null;
		}
	}
}
