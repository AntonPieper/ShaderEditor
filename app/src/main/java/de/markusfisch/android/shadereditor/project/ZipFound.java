package de.markusfisch.android.shadereditor.project;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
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
 * @param older  whether the ZIP is an earlier version
 * @param values the names of the controls that keep the value chosen
 * @param copies the wallpaper's that are of a file of it which stays
 */
public record ZipFound(String key, ProjectPath folder, ProjectPath runs,
		Said why, boolean older, List<String> values, ZipRecord came, ZipRecord zip,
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
				files::isFile), why, zip.isOlder(store.folder(), came), values, came, zip, update, Copies.NONE);
	}

	/** This, but it cannot be updated. */
	ZipFound refused(Said why) {
		return new ZipFound(key, folder, runs, why, older, values, came, zip, null,
				Copies.NONE);
	}

	/** This, where all is what the wallpaper has of the library it is in. */
	ZipFound shownBy(Copies all) {
		return new ZipFound(key, folder, runs, why, older, values, came, zip, update,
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

	/** The latest time in the ZIP, or in the one before. */
	public long time(boolean before) {
		return (before ? came : zip).newest();
	}

	/** Those an update does state to, without what both changed. */
	public List<String> files(LibraryUpdate.State state) {
		List<String> files = new ArrayList<>();
		Set<String> both = new HashSet<>(lost());
		for (HalfUpdate.Clash clash : clashes()) {
			both.add(clash.file());
		}
		for (String file : update.files().keySet()) {
			if (update.files().get(file) == state && !both.contains(file)) {
				files.add(file);
			}
		}
		return files;
	}

	/**
	 * The user's files that would go for one of another case: while there is
	 * one, the ZIP can only be unpacked beside it.
	 */
	public Set<String> lost() {
		return update.merged().lost();
	}

	/** What the user decides, also once it is decided. */
	public List<HalfUpdate.Clash> clashes() {
		return update.merged().clashes();
	}

	/** The first that is open, a text if there is one, or null. */
	public HalfUpdate.Clash open() {
		HalfUpdate.Clash open = null;
		for (HalfUpdate.Clash clash : clashes()) {
			if (clash.open() > 0 && (open == null ||
					!open.isText() && clash.isText())) {
				open = clash;
			}
		}
		return open;
	}

	/** Where clash is decided in the editor. */
	public ProjectPath text(HalfUpdate.Clash clash) {
		return update.half().merged(clash.file());
	}

	/** Whether something is decided that Abort would lose. */
	public boolean begun() {
		return update.half().begun();
	}

	/** Whether that is so of what was decided of another ZIP. */
	public boolean replaces() {
		return update.half().replaces();
	}

	/** Those of which what was decided goes, as the user changed them. */
	public Set<String> dropped() {
		return update.dropped();
	}

	/** Whether clash is one still, whatever else is decided since. */
	boolean has(HalfUpdate.Clash clash) {
		for (HalfUpdate.Clash one : update != null ? clashes()
				: List.<HalfUpdate.Clash>of()) {
			if (one.file().equals(clash.file()) &&
					Arrays.equals(one.yours(), clash.yours()) &&
					Arrays.equals(one.theirs(), clash.theirs())) {
				return true;
			}
		}
		return false;
	}

	private String asks() {
		StringBuilder asks = new StringBuilder(replaces() + "" + dropped());
		for (HalfUpdate.Clash clash : clashes()) {
			asks.append(clash.file()).append(" ").append(clash.open())
					.append(clash.choice()).append("\n");
		}
		return asks.toString();
	}

	/** Whether file is not there and stays so. */
	public boolean isGone(String file) {
		return update.merged().files().get(file) == null;
	}

	/** Whether now is what was shown. */
	public boolean shows(ZipFound now) {
		return key.equals(now.key) && folder.equals(now.folder) &&
				now.update != null && update.files().equals(now.update.files()) &&
				lost().equals(now.lost()) && asks().equals(now.asks()) &&
				values.equals(now.values);
	}
}
