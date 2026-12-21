package de.markusfisch.android.shadereditor.navigation;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import de.markusfisch.android.shadereditor.project.OpenProject;

/**
 * What was read of all the folders of a place, and what the drawer says
 * of it: it belongs to the place, not to the screen that shows it, so a
 * screen made again after a turn finds it as it was (see {@link Places}).
 * It holds no view, context or handler. Main thread, but for the fields
 * that say so.
 */
public final class PlaceReading {
	/** What the last walk read, or null. Any thread. */
	public volatile Contents known;
	/** What the last walk listed, or null. */
	public volatile List<OpenProject.Item> items;
	/** The files saved here since, by time. */
	public final Map<String, Long> touched = new ConcurrentHashMap<>();
	/** Whether there was more than it reads: nothing is known then. */
	public boolean tooMuch;
	/** What the folders hold and what the first level says of it. */
	public final Holdings holdings = new Holdings();
}
