package de.markusfisch.android.shadereditor.app;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Which launcher entry the app has. Every icon is an activity-alias in
 * the manifest and exactly one of them is enabled, so there is one icon
 * on the home screen and in the app list. A change enables the new entry
 * before it disables the old one, so the app is never without one, and
 * a process that dies in between leaves two, which repair() cleans up.
 */
public final class AppIconChoice {
	/** A launcher entry as it is now, in the order of the manifest. */
	public record Entry(@NonNull String component, boolean enabled) {
	}

	/** Enable or disable one entry. */
	public record Change(@NonNull String component, boolean enabled) {
	}

	private AppIconChoice() {
	}

	/**
	 * The entry that counts: the first enabled one, or the first (the
	 * default) when a removed alias left none.
	 */
	@NonNull
	public static String chosen(@NonNull List<Entry> entries) {
		for (Entry entry : entries) {
			if (entry.enabled()) {
				return entry.component();
			}
		}
		return entries.get(0).component();
	}

	/**
	 * What to do, in this order, so that target is the only entry
	 * enabled: it is enabled first, then the others are disabled.
	 */
	@NonNull
	public static List<Change> choose(@NonNull List<Entry> entries,
			@NonNull String target) {
		var changes = new ArrayList<Change>();
		boolean known = false;
		for (Entry entry : entries) {
			if (entry.component().equals(target)) {
				known = true;
				if (!entry.enabled()) {
					changes.add(new Change(target, true));
				}
			}
		}
		if (!known) {
			return changes;
		}
		for (Entry entry : entries) {
			if (!entry.component().equals(target) && entry.enabled()) {
				changes.add(new Change(entry.component(), false));
			}
		}
		return changes;
	}

	/** What leaves exactly one entry enabled, whatever state it is in. */
	@NonNull
	public static List<Change> repair(@NonNull List<Entry> entries) {
		return entries.isEmpty()
				? new ArrayList<>()
				: choose(entries, chosen(entries));
	}
}
