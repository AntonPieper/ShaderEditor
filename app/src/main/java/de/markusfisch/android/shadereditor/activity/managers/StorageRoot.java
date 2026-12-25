package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.adapter.Samples;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.LastOpened;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.Recent;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Shot;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/**
 * What the top level, the library's root, lists that leads elsewhere:
 * Explore before the user's folders, and what was opened from elsewhere
 * after them. Without the library it lists these alone.
 */
final class StorageRoot {
	private final Context context;
	// What was found to be lost when it was gone into.
	private final Set<String> lost = new HashSet<>();
	private List<ProjectSessions.Recent> places = List.of();
	private List<LastOpened> opened = List.of();
	// The picture of what runs in each place, by its session.
	private Map<String, Shot> pictures = Map.of();
	@Nullable
	private OtherShaders others;
	// The session of the examples, which Explore leads into, or null while
	// it is not known.
	@Nullable
	private String examples;
	// Whether the person has no shader of their own yet.
	private boolean first;
	// What the top says until the library is open, and when it cannot be.
	private Notice waiting = new Notice(Notice.Kind.READING, null);

	StorageRoot(@NonNull Context context) {
		this.context = context;
	}

	/** Takes what the top says while the library is not open. */
	void setWaiting(@NonNull Notice notice) {
		waiting = notice;
	}

	/**
	 * The top while the library is not open: what leads out of it needs
	 * none.
	 */
	@NonNull
	Listing list() {
		List<Listing.Section> sections = new ArrayList<>();
		sections.add(Listing.Section.listed(
				context.getString(R.string.nav_explore), mounts()));
		sections.add(Listing.Section.listed(null, places()));
		return new Listing(UserFilesProvider.TITLE, null, false, false,
				Listing.Bar.OPEN, sections, waiting);
	}

	/** Takes the picture of what runs in each place, by its session. */
	void setPictures(@NonNull Map<String, Shot> pictures) {
		this.pictures = pictures;
	}

	/**
	 * Takes the picture kept for the file at path of the folder opened
	 * before with key, which runs there or not: the rows that show it.
	 */
	void setPicture(@NonNull String key, @NonNull String path,
			@NonNull Shot shot, boolean runs) {
		if (runs) {
			pictures = new HashMap<>(pictures);
			pictures.put(key, shot);
		}
		List<LastOpened> pictured = new ArrayList<>(opened);
		for (int i = 0; i < pictured.size(); ++i) {
			LastOpened one = pictured.get(i);
			if (one.key().equals(key) && one.path().equals(path)) {
				pictured.set(i, new LastOpened(key, path, one.from(),
						one.name(), shot, one.opened()));
			}
		}
		opened = pictured;
	}

	/** Takes the shaders of other people, which Explore says are new. */
	void setOthers(@Nullable OtherShaders others) {
		this.others = others;
	}

	/** Takes the session of the examples, which Explore leads into. */
	void setExamples(@Nullable String key) {
		examples = key;
	}

	/** Takes whether the person has no shader of their own yet. */
	void setFirst(boolean first) {
		this.first = first;
	}

	/** What stands under the path of Explore then, or null. */
	@Nullable
	String hint() {
		return first ? context.getString(R.string.nav_explore_wallpaper)
				: null;
	}

	/** Takes what the person opened, the last one first. */
	void setOpened(@NonNull List<Projects.Seen> read) {
		List<LastOpened> opened = new ArrayList<>();
		for (Projects.Seen one : read) {
			ProjectSessions.Kind kind = one.kind();
			opened.add(new LastOpened(one.id(), one.path().toString(),
					kind == null ? null
							: kind == ProjectSessions.Kind.EXAMPLES
							? context.getString(R.string.nav_examples)
							: kind == ProjectSessions.Kind.COMMUNITY
							? context.getString(R.string.nav_community)
							: kind == ProjectSessions.Kind.DOCUMENT
							? context.getString(R.string.nav_single_file)
							: one.name(),
					kind == ProjectSessions.Kind.COMMUNITY ||
							kind == ProjectSessions.Kind.DOCUMENT
							? one.name() : null,
					one.shot(), one.opened()));
		}
		this.opened = opened;
	}

	@NonNull
	List<LastOpened> opened() {
		return opened;
	}

	/** Takes what was opened from elsewhere. */
	void setPlaces(@NonNull List<ProjectSessions.Recent> places) {
		this.places = places;
	}

	void setLost(@NonNull String key, boolean isLost) {
		if (isLost) {
			lost.add(key);
		} else {
			lost.remove(key);
		}
	}

	/** The folder or file opened from elsewhere with key, or null. */
	Recent find(@NonNull String key) {
		for (Recent place : recent()) {
			if (place.key().equals(key)) {
				return place;
			}
		}
		return null;
	}

	/**
	 * The rows of Explore's two places, above everything: nothing of them
	 * is asked for, and until the session of the examples is known a tap
	 * on one waits for it.
	 */
	@NonNull
	List<Row> mounts() {
		Level root = examples != null ? Level.root(examples) : null;
		List<Row> pictures = new ArrayList<>();
		for (int resource : resources().subList(0, 2)) {
			pictures.add(Explore.picture(resource));
		}
		List<Row> rows = new ArrayList<>(List.of(Explore.block(
				Explore.EXAMPLES, context.getString(R.string.nav_examples),
				context.getString(R.string.nav_examples_line), null, root,
				pictures)));
		if (others != null) {
			rows.add(others.block(root));
		}
		return rows;
	}

	/**
	 * The pictures of the line of Explore: the first example of each of
	 * its first subjects that has one in the app's resources.
	 */
	@NonNull
	static List<Integer> resources() {
		List<Integer> pictures = new ArrayList<>();
		for (String subject : Explore.SUBJECTS.subList(0,
				Explore.PICTURES)) {
			for (Samples.Sample sample : Samples.ALL) {
				if (sample.path().startsWith(subject + "/")) {
					pictures.add(sample.thumbId());
					break;
				}
			}
		}
		return pictures;
	}

	/** What was opened from elsewhere, the one opened last first. */
	@NonNull
	List<Row> places() {
		return Recent.rows(recent(), pictures,
				context.getString(R.string.nav_single_file),
				context.getString(R.string.nav_cannot_be_opened));
	}

	@NonNull
	private List<Recent> recent() {
		List<Recent> recent = new ArrayList<>();
		for (ProjectSessions.Recent place : places) {
			recent.add(new Recent(place.id(), place.locator().kind() ==
					ProjectSessions.Kind.DOCUMENT, place.shownName(),
					place.location(), place.opened(), place.unsaved(),
					lost.contains(place.id())));
		}
		return recent;
	}
}
