package de.markusfisch.android.shadereditor.navigation;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

import de.markusfisch.android.shadereditor.project.Shot;

/**
 * My shaders by when they were changed, wherever they lie: the three
 * changed last for the first level, and all of them under This week,
 * Last week and the months for its level All shaders. They come from
 * what {@link Contents} read, the one changed last first; a shader
 * with parts is one, named as its folder is.
 */
public final class Latest {
	/** How many the first level shows. */
	public static final int FIRST = 3;
	/** How many rows All shaders reads pictures for at a time. */
	public static final int PAGE = 60;

	/** The words, in the user's language. */
	public interface Words {
		long now();

		TimeZone zone();

		Locale locale();

		String today();

		String thisWeek();

		String lastWeek();

		/** Of a shader whose time is not known. */
		String undated();

		/** "7 files", as a folder's line says it. */
		String holdsFiles(int count);

		/** The line of a folder that is a library, whatever it holds. */
		String library();

		/** "in Water". */
		String in(String folder);

		/** The pattern of a date without its year, such as "MMM d". */
		String datePattern();
	}

	/** Shaders under a heading, each with the day it says. */
	public record Group(String heading, List<Contents.Entry> entries,
			List<String> days) {
	}

	private final List<Contents.Entry> all;

	// What each folder that is one shader holds, by its path.
	private final Map<String, Contents.Folder> projects;

	/** @param all the shaders of the place, the one changed last first */
	public Latest(List<Contents.Entry> all) {
		this(all, Map.of());
	}

	private Latest(List<Contents.Entry> all,
			Map<String, Contents.Folder> projects) {
		this.all = all;
		this.projects = projects;
	}

	/** What the folders of a reading hold, or null when it is none. */
	public static Latest of(Contents contents) {
		Contents.Folder root = contents != null ? contents.of("") : null;
		if (root == null) {
			return null;
		}
		Map<String, Contents.Folder> projects = new HashMap<>();
		for (Contents.Entry entry : root.entries) {
			if (entry.hasParts()) {
				projects.put(entry.project(),
						contents.of(entry.project()));
			}
		}
		return new Latest(root.entries, projects);
	}

	public List<Contents.Entry> all() {
		return all;
	}

	/** The shaders the first level shows. */
	public List<Contents.Entry> first() {
		return all.subList(0, Math.min(FIRST, all.size()));
	}

	/** Whether a shader lies in a folder, as a folder of mine holds one. */
	public boolean inFolder() {
		for (Contents.Entry entry : all) {
			if (entry.path().indexOf('/') >= 0) {
				return true;
			}
		}
		return false;
	}

	/** The folder a shader lies in, or "": that of a project is above it. */
	static String place(Contents.Entry entry) {
		String folder = parent(entry.path());
		return entry.hasParts() ? parent(entry.project()) : folder;
	}

	private static String parent(String path) {
		return path.substring(0, Math.max(0, path.lastIndexOf('/')));
	}

	/**
	 * The row of a shader: a tile with its picture or without, saying
	 * under its name what line says.
	 */
	public static Row row(Contents.Entry entry, Shot shot, String line) {
		// As its folder lists it: a file is text named as a shader, which
		// a folder with parts, called by its folder, is not.
		Row.Kind kind = entry.hasParts()
				? Row.Kind.SHADER
				: Row.Kind.TEXT;
		// Its sign is its main shader's: a folder's name says nothing.
		return new Row(entry.path(), kind, Face.of(kind, entry.hasParts()
				? entry.part()
				: entry.name(), shot).with(line, null),
				entry.name(), line, entry.changed(), null,
				EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	/**
	 * The paths whose pictures and menus are wanted: the first count of
	 * what stands and of what was read last, so that a shader that comes
	 * new among them has its picture when it does.
	 */
	public static Set<Contents.Entry> wanted(Latest standing,
			Latest read, int count) {
		Set<Contents.Entry> wanted = new LinkedHashSet<>();
		for (Latest of : new Latest[]{standing, read}) {
			if (of != null) {
				wanted.addAll(of.all.subList(0, Math.min(count,
						of.all.size())));
			}
		}
		return wanted;
	}

	/** What stands where the first level will show its shaders. */
	public static List<Row> waiting() {
		return waiting(FIRST);
	}

	/** The places of count shaders that are still to come. */
	public static List<Row> waiting(int count) {
		List<Row> rows = new ArrayList<>();
		for (int i = 0; i < count; ++i) {
			rows.add(new Row("", Row.Kind.SHADER, Face.of(Row.Kind.SHADER,
					"", null).with(" ", null), "", " ", 0, null,
					EnumSet.noneOf(Row.Mark.class),
					EnumSet.noneOf(Row.Action.class)));
		}
		return rows;
	}

	/** The rows of the first level; {@link #line} says where each lies. */
	public List<Row> firstRows(Map<String, Shot> pictures, Words words) {
		List<Row> rows = new ArrayList<>();
		for (Contents.Entry entry : first()) {
			rows.add(row(entry, pictures.get(entry.path()),
					line(entry, null, words)));
		}
		return rows;
	}

	/** "in Water", what its folder's row says for one with parts, or null. */
	String line(Contents.Entry entry, String day, Words words) {
		String folder = place(entry);
		Contents.Folder project = entry.hasParts()
				? projects.get(entry.project()) : null;
		String where = entry.hasParts()
				? project == null ? null
				: project.library ? words.library()
				: words.holdsFiles(project.files)
				: folder.isEmpty() ? null : words.in(folder);
		return day == null ? where : where == null ? day : day + ", " + where;
	}

	/**
	 * The first count of the shaders under their headings, as of now in
	 * zone: this week as the region says it begins, last week, then the
	 * months, a month of another year with its year; each says its day.
	 * A time in the future is now; none is under its own heading, last.
	 *
	 * @param firstDay a Calendar day the week begins with, 0 for what
	 *                 locale says
	 */
	public List<Group> groups(int count, long now, TimeZone zone,
			Locale locale, int firstDay, Words words) {
		Calendar at = Calendar.getInstance(zone, locale);
		if (firstDay != 0) {
			at.setFirstDayOfWeek(firstDay);
		}
		at.setTimeInMillis(now);
		int year = at.get(Calendar.YEAR);
		midnight(at);
		long today = at.getTimeInMillis();
		at.add(Calendar.DAY_OF_MONTH, -((at.get(Calendar.DAY_OF_WEEK) -
				at.getFirstDayOfWeek() + 7) % 7));
		long week = at.getTimeInMillis();
		at.add(Calendar.DAY_OF_MONTH, -7);
		long before = at.getTimeInMillis();
		SimpleDateFormat weekday = format("EEE", zone, locale);
		SimpleDateFormat date = format(words.datePattern(), zone, locale);
		SimpleDateFormat month = format("LLLL", zone, locale);
		SimpleDateFormat other = format("LLLL yyyy", zone, locale);
		List<Group> groups = new ArrayList<>();
		String heading = null;
		for (Contents.Entry entry : all.subList(0,
				Math.min(count, all.size()))) {
			long time = Math.min(entry.changed(), now);
			String day;
			String under;
			if (time <= 0) {
				under = words.undated();
				day = null;
			} else if (time >= before) {
				under = time >= week ? words.thisWeek() : words.lastWeek();
				day = time >= today ? words.today() : weekday.format(time);
			} else {
				at.setTimeInMillis(time);
				under = capital(at.get(Calendar.YEAR) == year
						? month.format(time)
						: other.format(time), locale);
				day = date.format(time);
			}
			if (!under.equals(heading)) {
				groups.add(new Group(under, new ArrayList<>(),
						new ArrayList<>()));
				heading = under;
			}
			groups.get(groups.size() - 1).entries().add(entry);
			groups.get(groups.size() - 1).days().add(day);
		}
		return groups;
	}

	/**
	 * The level of All shaders. It has the menu of every level that lists
	 * shaders (Pictures or List); its days leave no order to choose.
	 */
	public static Listing listing(String title,
			List<Listing.Section> sections, Notice notice) {
		return new Listing(title, null, false, true, Listing.Bar.NEW,
				sections, notice);
	}

	/**
	 * The sections of All shaders: the groups of the first count, rows
	 * with their pictures, and Show more after them if there are more.
	 */
	public List<Listing.Section> sections(int count, int firstDay,
			Map<String, Shot> pictures, Words words, String more,
			String shownOf) {
		List<Listing.Section> sections = new ArrayList<>();
		for (Group group : groups(count, words.now(), words.zone(),
				words.locale(), firstDay, words)) {
			List<Row> rows = new ArrayList<>();
			for (int i = 0; i < group.entries().size(); ++i) {
				Contents.Entry entry = group.entries().get(i);
				rows.add(row(entry, pictures.get(entry.path()),
						line(entry, group.days().get(i), words)));
			}
			sections.add(new Listing.Section(group.heading(), rows));
		}
		if (count < all.size() && !sections.isEmpty()) {
			sections.get(sections.size() - 1).rows().add(Reading.more("", more,
					shownOf, count, all.size()));
		}
		return sections;
	}

	private static SimpleDateFormat format(String pattern, TimeZone zone,
			Locale locale) {
		SimpleDateFormat format = new SimpleDateFormat(pattern, locale);
		format.setTimeZone(zone);
		return format;
	}

	private static String capital(String text, Locale locale) {
		return text.isEmpty() ? text : text.substring(0, 1)
				.toUpperCase(locale) + text.substring(1);
	}

	private static void midnight(Calendar at) {
		at.set(Calendar.HOUR_OF_DAY, 0);
		at.set(Calendar.MINUTE, 0);
		at.set(Calendar.SECOND, 0);
		at.set(Calendar.MILLISECOND, 0);
	}
}
