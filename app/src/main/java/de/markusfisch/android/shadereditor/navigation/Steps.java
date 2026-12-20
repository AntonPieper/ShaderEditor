package de.markusfisch.android.shadereditor.navigation;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

/**
 * What the row of pictures behind the shader's name decides without
 * Android: whether there is a row, the list of a shader that was opened
 * from none, its tiles, and what closes it.
 */
public final class Steps {
	private Steps() {
	}

	/**
	 * Whether the name opens a row: another shader is left in the list,
	 * and the file in the editor is the one that runs, as it is not while
	 * a part of a shader is edited.
	 *
	 * @param left the shaders of the list that are still there
	 */
	public static boolean canStep(@NonNull List<OpenedFrom.Entry> left,
			@NonNull OpenedFrom.Entry open, boolean runs) {
		if (!runs) {
			return false;
		}
		for (OpenedFrom.Entry entry : left) {
			if (!entry.equals(open)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The list of the folder a shader lies in, as a shader opened from no
	 * list has it, from what the last walk of its place read: the shaders
	 * lying in that folder, in the order the drawer lists them, a shader
	 * with parts as one; null where it stands alone or nothing was read.
	 *
	 * @param name   what the folder is called where it is the root
	 * @param byName whether the drawer lists by name, not by last change
	 */
	@Nullable
	public static OpenedFrom ofFolder(@NonNull String key,
			@Nullable Contents known, @NonNull OpenedFrom.Entry open,
			@NonNull String name, boolean byName) {
		String place = Latest.place(new Contents.Entry(open.path(), false,
				0));
		Contents.Folder folder = known != null ? known.of(place) : null;
		if (folder == null) {
			return null;
		}
		List<Contents.Entry> shaders = new ArrayList<>();
		for (Contents.Entry entry : folder.entries) {
			if (!entry.image() && Latest.place(entry).equals(place)) {
				shaders.add(entry);
			}
		}
		if (byName) {
			Collections.sort(shaders, (a, b) -> {
				int order = String.CASE_INSENSITIVE_ORDER.compare(a.name(),
						b.name());
				return order != 0 ? order : a.path().compareTo(b.path());
			});
		}
		List<OpenedFrom.Entry> entries = new ArrayList<>();
		for (Contents.Entry entry : shaders) {
			entries.add(new OpenedFrom.Entry(key, entry.path()));
		}
		return entries.size() > 1 && entries.contains(open)
				? new OpenedFrom(OpenedFrom.Kind.FOLDER,
				place.isEmpty() ? name
						: place.substring(place.lastIndexOf('/') + 1),
				entries)
				: null;
	}

	/**
	 * The tiles of the row: the drawer's own, a picture and the whole
	 * name, the one open selected, and where the list mixes folders the
	 * folder under the name. Two shaders of the same path in different
	 * folders are two tiles.
	 *
	 * @param pictures the PNGs read so far, by entry
	 * @param others   the rows of those that are somebody else's, by entry
	 * @param in       "in %s", for the folder of a shader, said for every
	 *                 tile and shown under it where shown is set
	 * @param shown    whether the folder stands under the name: where the
	 *                 list mixes folders
	 */
	@NonNull
	public static List<Item> items(@NonNull List<OpenedFrom.Entry> left,
			@NonNull OpenedFrom.Entry open,
			@NonNull Map<OpenedFrom.Entry, byte[]> pictures,
			@NonNull Map<OpenedFrom.Entry, Row> others,
			@NonNull String in, boolean shown) {
		List<Item> items = new ArrayList<>(left.size());
		for (OpenedFrom.Entry entry : left) {
			String folder = entry.folder();
			String line = !folder.isEmpty()
					? String.format(in,
					folder.substring(folder.lastIndexOf('/') + 1))
					: null;
			Row other = others.get(entry);
			Row row = other != null ? other
					: new Row(entry.key() + "\u0000" + entry.path(),
					Row.Kind.SHADER, Face.of(Row.Kind.SHADER, entry.name(),
					pictures.get(entry)).with(shown ? line : null, null),
					entry.name(), line, 0, null, EnumSet.noneOf(Row.Mark.class),
					EnumSet.noneOf(Row.Action.class));
			// The running one says it by standing selected, once.
			items.add(new Item(null, -1, false, row, true,
					entry.equals(open), EnumSet.noneOf(Row.Mark.class),
					Tap.OPEN_AND_RUN));
		}
		return items;
	}

	/**
	 * Whether a touch closes the row that is open: only one on the code,
	 * where the touch is ours; the picture's is the shader's, and one on
	 * the row is its own.
	 */
	public static boolean closesOnTouch(boolean overRow,
			boolean codeShown) {
		return !overRow && codeShown;
	}
}
