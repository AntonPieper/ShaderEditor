package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Four people change one shader and send it round, each with a library of
 * their own, at random: what one of them changed never goes without a
 * question by a ZIP whose text was made without knowing of it.
 */
@RunWith(RobolectricTestRunner.class)
public class SharedZipModelTest {
	private static final ProjectPath WALK = ProjectPath.of("Walk");
	private static final ProjectPath MAIN = ProjectPath.of("Walk/main.frag");
	// One the shader does not read: it goes along where it is ticked.
	private static final ProjectPath MORE = ProjectPath.of("Walk/more.txt");

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	// Every change of a line is an event; known are those a text was made
	// with, whoever made them. last: those that made each line as it is.
	private static final class Text {
		final List<String> lines = new ArrayList<>();
		final Set<Integer> known = new HashSet<>();
		final Map<String, Set<Integer>> last = new HashMap<>();
		// Every line its makers ever had before them.
		final Set<String> had = new HashSet<>();
		// The other file, or null, and what somebody deleted of it: a ZIP
		// without it does not say whether it was deleted or left out.
		String more;
		final Set<String> deleted = new HashSet<>();

		Text() {
		}

		Text(Text of) {
			lines.addAll(of.lines);
			known.addAll(of.known);
			last.putAll(of.last);
			had.addAll(of.had);
			had.addAll(of.lines);
			more = of.more;
			had.add(more);
			deleted.addAll(of.deleted);
		}

		byte[] bytes() {
			return (String.join("\n", lines) + "\n").getBytes(
					StandardCharsets.UTF_8);
		}
	}

	private record Sent(Text text, String says) {
	}

	private final class Person {
		final Library library;
		Text text;
		// What it received last, which is all there was before the ids.
		ZipRecord last;
		// What they typed themselves, not after another's text, and whether
		// they ever shared more than they had received.
		final Set<String> own = new HashSet<>();
		boolean shared;
		final Set<String> received = new HashSet<>();
		long time = 1000;

		Person(int i) throws IOException {
			library = new Library(temp.newFolder(), temp.newFolder());
		}

		void store() throws IOException {
			File file = new File(library.folder(), MAIN.toString());
			file.getParentFile().mkdirs();
			Files.write(file.toPath(), text.bytes());
			File other = new File(library.folder(), MORE.toString());
			if (text.more != null) {
				Files.write(other.toPath(), text.more.getBytes(
						StandardCharsets.UTF_8));
			} else {
				Files.deleteIfExists(other.toPath());
			}
		}
	}

	private int events;
	private int fresh;
	private int answers;
	private int asked;
	private int lost;
	private int undone;
	// Of the answers and the losses those by a ZIP that says nothing, and
	// what the rule before the ids would have lost in the same place.
	private int silentAnswers;
	private int silentLost;
	private int beforeLost;
	// Those where nobody wrote in the folder and it was never shared: what
	// others wrote may go then, as before, but no word of the user's.
	private int untouched;
	private int othersLost;
	// Whether all is as before the ids: no ZIP has any, no sharing is kept.
	private boolean before;
	private int unknown;

	private void changed(Text text, String line) {
		int event = ++events;
		text.known.add(event);
		text.had.add(line);
		text.had.addAll(text.lines);
		text.last.put(line, Set.of(event));
	}

	private void edit(Random random, Text text, int values) {
		if (random.nextInt(8) == 0) {
			if (text.more != null && random.nextBoolean()) {
				// With all it was before.
				text.had.add(text.more);
				text.deleted.addAll(text.had);
				text.more = null;
			} else {
				text.had.add(text.more);
				text.more = "more " + ++fresh + "\n";
			}
			return;
		}
		int i = random.nextInt(text.lines.size());
		int what = random.nextInt(10);
		String old = text.lines.get(i);
		if (what == 0 && text.lines.size() > 6) {
			text.lines.remove(i);
			changed(text, old);
		} else if (what == 1) {
			String line = "float x" + ++fresh + " = 1.0;";
			text.lines.add(i, line);
			changed(text, line);
		} else {
			put(text, i, old.replaceFirst(" =.*", "") + " = " + (values > 0
					? random.nextInt(values) : ++fresh) + ".0;");
		}
	}

	private void put(Text text, int i, String line) {
		String old = text.lines.get(i);
		if (!old.equals(line)) {
			text.lines.set(i, line);
			changed(text, old);
			changed(text, line);
		}
	}

	// A line typed after another's text, without its ZIP.
	private void copy(Random random, Text text, List<String> from) {
		for (String line : from) {
			for (int i = 0; i < text.lines.size(); ++i) {
				if (!text.lines.get(i).equals(line) && text.lines.get(i)
						.startsWith(line.replaceFirst("=.*", "="))) {
					put(text, i, line);
					return;
				}
			}
		}
	}

	private Sent send(Person person, boolean ticked) throws IOException {
		person.store();
		Text text = new Text(person.text);
		text.more = ticked ? text.more : null;
		File zip = Sharing.of(person.library.files(), null, MAIN,
				BuiltinNames.ALL).write(person.library.files(), text.more !=
						null ? List.of(MORE.toString()) : List.of(),
				OwnNumbers.NONE, () -> true, temp.newFolder(), "Walk", null,
				person.library, 1f, "1", person.time += 2000);
		Unzip read = new Unzip(temp.newFolder());
		read.readShared(zip);
		// At a time of its own, not of this fast test.
		ZipRecord record = read.record();
		if (before) {
			return new Sent(text, null);
		}
		// What came and is passed on as it is keeps its ids: nobody wrote.
		person.shared |= !person.received.contains(record.ids().get(0));
		new ZipRecord(WALK, record.zip(), record.newest(), person.time,
				record.files(), record.texts(), record.ids())
				.keepBeside(person.library.store().folder(), true);
		try (ZipFile file = new ZipFile(zip)) {
			for (ZipEntry entry : Collections.list(file.entries())) {
				if (entry.getName().endsWith(ZipOrigin.FILE)) {
					return new Sent(text, new String(file
							.getInputStream(entry).readAllBytes(),
							StandardCharsets.UTF_8));
				}
			}
		}
		throw new AssertionError("it does not say what it is");
	}

	private void take(Person person, Sent sent) throws Exception {
		List<String> files = new ArrayList<>(List.of("Walk/main.frag",
				new String(sent.text.bytes(), StandardCharsets.UTF_8)));
		if (sent.text.more != null) {
			files.addAll(List.of(MORE.toString(), sent.text.more));
		}
		if (sent.says != null) {
			files.addAll(List.of("Walk/" + ZipOrigin.FILE, sent.says));
		}
		Unzip read = new Unzip(temp.newFolder());
		assertEquals(null, read.read(new ByteArrayInputStream(
				ZipRecordTest.zip(person.time += 2000, files.toArray(
						new String[0]))), "Walk.zip", "Untitled"));
		ZipRecord zip = read.record();
		ZipRecord record = new ZipRecord(WALK, zip.zip(), zip.newest(),
				person.time, zip.files(), zip.texts(), zip.ids());
		File state = person.library.store().folder();
		if (person.text == null) {
			person.text = new Text(sent.text);
			person.store();
			assertTrue(record.keep(state));
			person.last = record;
			person.received.addAll(firstOf(record));
			return;
		}
		person.store();
		ZipRecord came = zip.find(person.library.store(),
				person.library.files());
		if (came == null) {
			++unknown;
			return;
		} else if (zip.age(came) == ZipRecord.Age.SAME) {
			return;
		}
		++answers;
		ZipUpdate update = ZipUpdate.of(person.library.store(),
				person.library.files(), came, zip, BuiltinNames.ALL);
		Text mine = person.text;
		boolean loses = loses(update, mine, sent.text, null);
		if (!zip.ids().isEmpty() && !person.shared && person.last != null &&
				isAs(mine, person.last)) {
			++untouched;
			othersLost += loses ? 1 : 0;
			lost += loses(update, mine, sent.text, person.own) ? 1 : 0;
		} else {
			lost += loses ? 1 : 0;
		}
		if (zip.ids().isEmpty()) {
			++silentAnswers;
			silentLost += loses ? 1 : 0;
			beforeLost += person.last != null && loses(ZipUpdate.of(
					person.library.store(), person.library.files(),
					person.last, zip, BuiltinNames.ALL), mine, sent.text,
					null)
					? 1 : 0;
		}
		Text merged = new Text(mine);
		merged.known.addAll(sent.text.known);
		merged.deleted.addAll(sent.text.deleted);
		merged.had.addAll(sent.text.had);
		merged.had.addAll(sent.text.lines);
		merged.had.add(sent.text.more);
		Set<String> all = new HashSet<>(mine.last.keySet());
		all.addAll(sent.text.last.keySet());
		all.addAll(mine.lines);
		all.addAll(sent.text.lines);
		if (!update.merged().clashes().isEmpty()) {
			++asked;
			// Decided for one's own.
			for (String line : all) {
				if (mine.lines.contains(line) !=
						sent.text.lines.contains(line)) {
					changed(merged, line);
				}
			}
			if (mine.more == null && sent.text.more != null) {
				merged.deleted.addAll(merged.had);
				merged.deleted.add(sent.text.more);
			}
		} else {
			merged.more = more(update, mine);
			if (loses && merged.more == null) {
				// Counted: from here on the folder is one without it.
				merged.deleted.add(mine.more);
				merged.deleted.addAll(mine.had);
			}
			List<String> result = List.of(new String(update.merged().files()
					.get("main.frag"), StandardCharsets.UTF_8).split("\n"));
			merged.lines.clear();
			merged.lines.addAll(result);
			boolean bad = false;
			for (String line : all) {
				Set<Integer> own = mine.last.getOrDefault(line, Set.of());
				Set<Integer> theirs = sent.text.last.getOrDefault(line,
						Set.of());
				boolean is = mine.lines.contains(line);
				if (is != result.contains(line)) {
					// A line put back to what both came from counts for the
					// merge as never changed, as in Git: undone, not lost.
					bad |= !own.isEmpty() && Collections.disjoint(own,
							sent.text.known);
					merged.last.put(line, theirs);
				} else if (is == sent.text.lines.contains(line)) {
					Set<Integer> both = new HashSet<>(own);
					both.addAll(theirs);
					merged.last.put(line, both);
				}
			}
			if (bad) {
				++undone;
			}
		}
		person.text = merged;
		assertTrue(record.keepBeside(state, false));
		person.last = record;
		person.received.addAll(firstOf(record));
	}

	// The other file as the update leaves it.
	private static String more(ZipUpdate update, Text mine) {
		LibraryUpdate.State state = update.files().get("more.txt");
		return state == null || state == LibraryUpdate.State.KEPT ? mine.more
				: state == LibraryUpdate.State.GOES ? null
				: new String(update.merged().files().get("more.txt"),
						StandardCharsets.UTF_8);
	}

	private static List<String> firstOf(ZipRecord zip) {
		return zip.ids().isEmpty() ? List.of() : zip.ids().subList(0, 1);
	}

	private static boolean isAs(Text text, ZipRecord zip) {
		byte[] more = zip.texts().get("more.txt");
		return Arrays.equals(text.bytes(), zip.texts().get("main.frag")) &&
				(more == null || text.more != null && Arrays.equals(more,
						text.more.getBytes(StandardCharsets.UTF_8)));
	}

	// Whether a line goes unasked that nobody had who made the ZIP, or the
	// other file, which nobody deleted. Of own alone, if it is not null.
	private static boolean loses(ZipUpdate update, Text mine, Text theirs,
			Set<String> own) {
		if (!update.merged().clashes().isEmpty()) {
			return false;
		}
		List<String> result = List.of(new String(update.merged().files()
				.get("main.frag"), StandardCharsets.UTF_8).split("\n"));
		for (String line : mine.lines) {
			if (!result.contains(line) && !theirs.had.contains(line) &&
					(own == null || own.contains(line))) {
				return true;
			}
		}
		String more = more(update, mine);
		return mine.more != null && (own == null || own.contains(mine.more)) &&
				(more == null
				? !theirs.deleted.contains(mine.more)
				: !more.equals(mine.more) && !theirs.had.contains(mine.more));
	}

	// by hand: how often a ZIP was changed on a computer, its file left in;
	// silent: how often without that file.
	private String run(int runs, int values, double copies, double byHand,
			double silent) throws Exception {
		answers = asked = lost = undone = unknown = silentAnswers =
				silentLost = beforeLost = untouched = othersLost = 0;
		for (int seed = 0; seed < runs; ++seed) {
			Random random = new Random(seed);
			List<Person> people = new ArrayList<>();
			for (int i = 0; i < 4; ++i) {
				people.add(new Person(i));
			}
			Text first = new Text();
			for (int i = 0; i < 10; ++i) {
				first.lines.add("float v" + i + " = 0.0;");
			}
			first.more = "more\n";
			people.get(0).text = first;
			List<List<String>> seen = new ArrayList<>();
			List<Sent> sent = new ArrayList<>();
			for (int step = 0; step < 50; ++step) {
				Person person = people.get(random.nextInt(4));
				int what = random.nextInt(10);
				if (what < 4 && person.text != null) {
					Set<String> was = new HashSet<>(person.text.lines);
					was.add(person.text.more);
					if (random.nextDouble() < copies && !seen.isEmpty()) {
						copy(random, person.text, seen.get(random.nextInt(
								seen.size())));
					} else {
						edit(random, person.text, values);
						for (String line : person.text.lines) {
							if (!was.contains(line)) {
								person.own.add(line);
							}
						}
						if (!was.contains(person.text.more)) {
							person.own.add(person.text.more);
						}
					}
				} else if (what < 7 && person.text != null) {
					Sent one = send(person, random.nextInt(3) > 0);
					if (random.nextDouble() < byHand) {
						Text text = new Text(one.text);
						edit(random, text, values);
						one = new Sent(text, one.says);
					}
					if (random.nextDouble() < silent) {
						one = new Sent(one.text, null);
					}
					seen.add(one.text.lines);
					sent.add(one);
				} else if (!sent.isEmpty()) {
					// Also an old one, and one's own.
					take(person, sent.get(Math.max(0, sent.size() - 1 -
							random.nextInt(4))));
				}
			}
		}
		return "MODEL values " + values + " copies " + copies + " by hand " +
				byHand + " silent " + silent + ": answers " + answers +
				" asked " + asked + " unknown " + unknown + " undone " + undone +
				" lost " + (lost - silentLost) + " of " +
				(answers - silentAnswers) + " with ids, " + silentLost +
				" of " + silentAnswers + " without, before " + beforeLost +
				", others' " + othersLost + " of " + untouched +
				" untouched";
	}

	@Test
	public void nothingGoesWithoutAQuestion() throws Exception {
		int runs = 40;
		for (double copies : new double[]{0, 0.25}) {
			for (double[] kind : new double[][]{{0, 0}, {0.3, 0},
					{0, 0.3}}) {
				String said = run(runs, 0, copies, kind[0], kind[1]);
				System.out.println(said);
				assertEquals(said, 0, lost - silentLost);
				assertTrue(said, silentLost <= beforeLost);
			}
		}
	}
}
