package de.markusfisch.android.shadereditor.project;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The shader a ZIP is another version of, and what an update by it does.
 *
 * @param key    the session it is in, and folder its folder there
 * @param runs   what the shader runs, or null
 * @param why    why it cannot be updated; update is null then, and where the
 *               ZIP is the same
 * @param values the names of the controls that keep the value chosen
 * @param copies the wallpaper's that are of a file of it which stays
 */
public record ZipFound(String key, ProjectPath folder, ProjectPath runs,
		Said why, List<String> values, ZipRecord came, ZipRecord zip,
		ZipUpdate update, Copies copies) {
	/** What came says of the shader of zip, or null where none does. */
	static ZipFound of(String key, PictureStore store, ProjectStore files,
			ZipRecord zip, Builtins builtins) throws IOException {
		ZipRecord came = zip.find(store, files);
		if (came == null) {
			return null;
		}
		ZipUpdate update = null;
		Said why = null;
		List<String> values = new ArrayList<>();
		try {
			if (zip.age(came) != ZipRecord.Age.SAME) {
				update = ZipUpdate.of(store, files, came, zip, builtins);
				for (Map.Entry<ProjectPath, List<Control>> shader :
						update.controls().entrySet()) {
					for (Control control : shader.getValue()) {
						if (update.values().get(shader.getKey()).containsKey(
								control.key()) && !values.contains(
								control.name())) {
							values.add(control.name());
						}
					}
				}
			}
		} catch (LibraryAdding.Refused e) {
			why = e.said();
		}
		String folder = came.folder().toString();
		OpenProject.Manifest manifest = OpenProject.manifest(folder, files);
		return new ZipFound(key, came.folder(), ProjectManifest.mainShader(
				folder, manifest != null ? manifest.entry() : null,
				files::isFile), why, values, came, zip, update, Copies.NONE);
	}

	/** This, but it cannot be updated. */
	ZipFound refused(Said why) {
		return new ZipFound(key, folder, runs, why, values, came, zip, null,
				Copies.NONE);
	}

	/** This, where all is what the wallpaper has of the library it is in. */
	ZipFound shownBy(Copies all) {
		return new ZipFound(key, folder, runs, why, values, came, zip, update,
				new Copies(stays(all.home()), stays(all.lock()), all.own()));
	}

	private ProjectPath stays(ProjectPath file) {
		String in = folder + "/";
		return file != null && update != null &&
				file.toString().startsWith(in) && update.files().get(
				file.toString().substring(in.length())) !=
				LibraryUpdate.State.GOES ? file : null;
	}

	public boolean same() {
		return why == null && update == null;
	}

	public boolean older() {
		return zip.age(came) == ZipRecord.Age.OLDER;
	}

	/** The latest time in the ZIP, or in the one before. */
	public long time(boolean before) {
		return (before ? came : zip).newest();
	}

	/** Those an update does state to, without {@link #both}. */
	public List<String> files(LibraryUpdate.State state) {
		List<String> files = new ArrayList<>();
		Set<String> both = both();
		for (String file : update.files().keySet()) {
			if (update.files().get(file) == state && !both.contains(file)) {
				files.add(file);
			}
		}
		return files;
	}

	/** While there is one, the ZIP can only be unpacked beside it. */
	public Set<String> both() {
		return update.both();
	}

	/** Whether file is not there and stays so. */
	public boolean isGone(String file) {
		return update.merged().files().get(file) == null;
	}

	/** Whether now is what was shown. */
	boolean shows(ZipFound now) {
		return key.equals(now.key) && folder.equals(now.folder) &&
				now.update != null && update.files().equals(now.update.files()) &&
				both().equals(now.both()) && values.equals(now.values);
	}
}
