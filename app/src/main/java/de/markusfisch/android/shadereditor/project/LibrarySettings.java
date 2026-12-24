package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * What the app keeps about the files of the library that a file has no
 * place for: the quality a shader is drawn at, the most frames a second
 * it is drawn at, and the shader new ones are copied from. One small
 * file, replaced whole in one rename.
 * <p>
 * Anyone may read it, off the main thread; a file that cannot be read
 * then shows as the defaults. Only the queue the projects work on
 * changes it, and a change is refused while the file cannot be read, so
 * that what it holds is never written over by less.
 */
public final class LibrarySettings implements PictureStore.Follower {
	private static final String QUALITY = "quality";
	private static final String LIMIT = "limit";
	private static final String TEMPLATE = "template";

	private final File file;
	// What has not followed a rename or deletion yet, or null.
	private final Following following;

	LibrarySettings(File file) {
		this(file, null);
	}

	LibrarySettings(File file, Following following) {
		this.file = file;
		this.following = following;
	}

	// 1 when none is kept.
	public float quality(ProjectPath path) {
		// Where it is kept while a rename has not been followed; a path a file
		// left has nothing kept.
		ProjectPath stored = following != null
				? following.stored(path)
				: path;
		try {
			return stored != null ? read().quality(stored) : 1f;
		} catch (IOException e) {
			return 1f;
		}
	}

	// 0 when none is kept: as fast as the screen.
	public int frameRateLimit(ProjectPath path) {
		ProjectPath stored = following != null
				? following.stored(path)
				: path;
		try {
			return stored != null ? read().limit(stored) : 0;
		} catch (IOException e) {
			return 0;
		}
	}

	// Null for none.
	public ProjectPath template() {
		try {
			ProjectPath template = read().template();
			return following != null
					? root(following.current(template))
					: template;
		} catch (IOException e) {
			return null;
		}
	}

	static final class State {
		private final Map<String, Float> qualities = new LinkedHashMap<>();
		private final Map<String, Integer> limits = new LinkedHashMap<>();
		private String template;

		int limit(ProjectPath path) {
			Integer limit = limits.get(path.toString());
			return limit != null ? limit : 0;
		}

		float quality(ProjectPath path) {
			Float quality = qualities.get(path.toString());
			return quality != null ? quality : 1f;
		}

		// By path.
		Map<String, Float> qualities() {
			return qualities;
		}

		ProjectPath template() {
			ProjectParseResult<ProjectPath> path = template != null
					? ProjectPath.parse(template)
					: null;
			return path != null && path.isSuccess()
					? root(path.value())
					: null;
		}
	}

	// The template is a file of the library's root. One that went into a
	// folder is not it anymore.
	private static ProjectPath root(ProjectPath template) {
		return template != null && template.toString().indexOf('/') < 0
				? template
				: null;
	}

	// Nothing when there is none; throws when it is there and cannot be
	// read.
	synchronized State read() throws IOException {
		State state = new State();
		byte[] bytes = StateFile.read(file);
		if (bytes == null) {
			return state;
		}
		// One fact a line, its fields apart by tabs, the path last: a name holds
		// no tab and no line end.
		for (String line : new String(bytes, StandardCharsets.UTF_8)
				.split("\n")) {
			String[] fields = line.split("\t", 3);
			if (fields.length == 2 && fields[0].equals(TEMPLATE)) {
				state.template = fields[1];
			} else if (fields.length == 3 && fields[0].equals(QUALITY)) {
				try {
					state.qualities.put(fields[2],
							Float.parseFloat(fields[1]));
				} catch (NumberFormatException e) {
					// A line nothing wrote; the default applies.
				}
			} else if (fields.length == 3 && fields[0].equals(LIMIT)) {
				try {
					int limit = Integer.parseInt(fields[1]);
					if (limit > 0) {
						state.limits.put(fields[2], limit);
					}
				} catch (NumberFormatException e) {
					// A line nothing wrote; the default applies.
				}
			}
		}
		return state;
	}

	// Returns whether it is kept.
	synchronized boolean setQuality(ProjectPath path, float quality) {
		State state;
		try {
			state = read();
		} catch (IOException e) {
			return false;
		}
		if (quality == 1f) {
			state.qualities.remove(path.toString());
		} else {
			state.qualities.put(path.toString(), quality);
		}
		return write(state);
	}

	// None for 0 or less. Returns whether it is kept.
	synchronized boolean setFrameRateLimit(ProjectPath path, int limit) {
		State state;
		try {
			state = read();
		} catch (IOException e) {
			return false;
		}
		if (limit > 0) {
			state.limits.put(path.toString(), limit);
		} else {
			state.limits.remove(path.toString());
		}
		return write(state);
	}

	// None when null. Returns whether it is kept.
	synchronized boolean setTemplate(ProjectPath path) {
		State state;
		try {
			state = read();
		} catch (IOException e) {
			return false;
		}
		state.template = path != null ? path.toString() : null;
		return write(state);
	}

	// In one write; template only when none is chosen. Returns whether that
	// is kept.
	synchronized boolean adopt(Map<ProjectPath, Float> qualities,
			ProjectPath template) {
		State state;
		try {
			state = read();
		} catch (IOException e) {
			return false;
		}
		for (Map.Entry<ProjectPath, Float> quality : qualities.entrySet()) {
			if (quality.getValue() == 1f) {
				state.qualities.remove(quality.getKey().toString());
			} else {
				state.qualities.put(quality.getKey().toString(),
						quality.getValue());
			}
		}
		if (state.template() == null && root(template) != null) {
			state.template = template.toString();
		}
		return write(state);
	}

	// What is kept for from, or a file under it, for its copy at to too,
	// in place of what a file gone from there left. Returns whether that is kept.
	synchronized boolean copy(ProjectPath from, ProjectPath to) {
		State state;
		try {
			state = read();
		} catch (IOException e) {
			return false;
		}
		boolean changed = copy(state.qualities, from, to);
		changed |= copy(state.limits, from, to);
		return !changed || write(state);
	}

	private static <T> boolean copy(Map<String, T> kept, ProjectPath from,
			ProjectPath to) {
		boolean changed = false;
		for (Iterator<String> i = kept.keySet().iterator(); i.hasNext(); ) {
			if (within(i.next(), to)) {
				i.remove();
				changed = true;
			}
		}
		Map<String, T> copied = new LinkedHashMap<>();
		for (Map.Entry<String, T> one : kept.entrySet()) {
			String path = one.getKey();
			if (within(path, from)) {
				copied.put(to + path.substring(from.toString().length()),
						one.getValue());
			}
		}
		kept.putAll(copied);
		return changed || !copied.isEmpty();
	}

	private static boolean within(String path, ProjectPath folder) {
		return path.equals(folder.toString()) ||
				path.startsWith(folder + "/");
	}

	// What was kept for it, or a file under it, is kept for where it is
	// now, or forgotten. Returns whether that is kept.
	@Override
	public synchronized boolean follow(Journal.Move move) {
		State state;
		try {
			state = read();
		} catch (IOException e) {
			return false;
		}
		State next = new State();
		boolean changed = follow(state.qualities, next.qualities, move);
		changed |= follow(state.limits, next.limits, move);
		String template = state.template != null
				? followed(state.template, move)
				: null;
		// Not into a folder: there it is not the template anymore.
		next.template = template != null && template.indexOf('/') < 0
				? template
				: null;
		changed |= state.template != null &&
				!state.template.equals(next.template);
		return !changed || write(next);
	}

	@Override
	public Runnable keep(ProjectPath path) {
		float quality = quality(path);
		int limit = frameRateLimit(path);
		boolean template = path.equals(template());
		return () -> {
			adopt(Map.of(path, quality), template ? path : null);
			setFrameRateLimit(path, limit);
		};
	}

	// Returns whether a path moved or went.
	private static <V> boolean follow(Map<String, V> from, Map<String, V> to,
			Journal.Move move) {
		Map<String, V> followed = new LinkedHashMap<>();
		boolean changed = false;
		for (Map.Entry<String, V> kept : from.entrySet()) {
			String now = followed(kept.getKey(), move);
			if (kept.getKey().equals(now)) {
				to.put(now, kept.getValue());
			} else if (now != null) {
				followed.put(now, kept.getValue());
			}
			changed |= !kept.getKey().equals(now);
		}
		// What followed the file is what is kept for where it is now, whatever
		// was left there of a file that is gone.
		to.putAll(followed);
		return changed;
	}

	// Null when it was deleted.
	private static String followed(String path, Journal.Move move) {
		ProjectParseResult<ProjectPath> parsed = ProjectPath.parse(path);
		if (!parsed.isSuccess() || !move.touches(parsed.value())) {
			return path;
		}
		ProjectPath moved = move.moved(parsed.value());
		return moved != null ? moved.toString() : null;
	}

	private boolean write(State state) {
		StringBuilder sb = new StringBuilder();
		if (state.template != null) {
			sb.append(TEMPLATE).append('\t').append(state.template)
					.append('\n');
		}
		for (Map.Entry<String, Float> quality : state.qualities.entrySet()) {
			sb.append(QUALITY).append('\t')
					.append(String.format(Locale.ROOT, "%s",
							quality.getValue()))
					.append('\t').append(quality.getKey()).append('\n');
		}
		for (Map.Entry<String, Integer> limit : state.limits.entrySet()) {
			sb.append(LIMIT).append('\t').append(limit.getValue())
					.append('\t').append(limit.getKey()).append('\n');
		}
		return StateFile.replace(file,
				sb.toString().getBytes(StandardCharsets.UTF_8));
	}
}
