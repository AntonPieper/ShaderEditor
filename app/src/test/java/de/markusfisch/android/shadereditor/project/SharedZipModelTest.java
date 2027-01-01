package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.After;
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

	private final int most = ZipRecord.most;

	@After
	public void goOn() {
		ZipRecord.most = most;
	}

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
		// What was not ticked when it was shared: its makers may know nothing
		// of it.
		final Set<String> left = new HashSet<>();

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
			left.addAll(of.left);
		}

		byte[] bytes() {
			return (String.join("\n", lines) + "\n").getBytes(
					StandardCharsets.UTF_8);
		}
	}

	// was: the one it was made from by hand, or null.
	private record Sent(Text text, String says, Sent was) {
	}

	// What an Undo brings back, and takes away again.
	private record Undo(Text text, ZipRecord last, Set<String> acts,
			ZipRecord record, boolean lacks) {
	}

	private final class Person {
		final Library library;
		Text text;
		// What it received last, which is all there was before the ids.
		ZipRecord last;
		// What they typed themselves, not after another's text, and whether
		// they type at all.
		final Set<String> own = new HashSet<>();
		final boolean writes;
		// Each line and file they changed in any way, or decided.
		final Set<String> acts = new HashSet<>();
		long time = 1000;
		// What the clock is off by.
		long off;
		// A ZIP that was read and waits for its update, and when it was.
		Sent open;
		long opened;
		// Of the last update, until they type.
		Undo undo;
		// Whether one they took left files out, which they may not know of.
		boolean lacks;
		// Whether what it brought was shared since.
		boolean passed;

		Person(boolean writes) throws IOException {
			this.writes = writes;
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

	// What was known to who made the ZIP of each id.
	private final Map<String, Set<Integer>> made = new HashMap<>();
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
	// Those where the folder is as the last ZIP came: what others wrote may
	// go then, as before, but no word of the user's.
	private int untouched;
	private int othersLost;
	// Of ZIPs that name one known here: "up to date" though others' words differ, "changed here" or a conflict
	// though who made the ZIP knew all that is here, and a file that goes
	// though it was only not ticked.
	private int untrueSame;
	private int untrueChanged;
	private int leftGone;
	// Rows under "Stays here" for a file that nobody changed, as it only was
	// not ticked, and those whose file does not stay.
	private int leftStays;
	private int untrueStays;
	private int undos;
	// ZIPs that do not say that their maker may lack files.
	private int untold;
	// Words of the user's that go by what is called an older version.
	private int olderLost;
	private int olders;
	private String first;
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

	// file: one of how many changes is of the other file.
	private void edit(Random random, Text text, int values, int file) {
		if (random.nextInt(file) == 0) {
			text.known.add(++events);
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

	// Not by a ZIP of before: it is as if nothing had come.
	private void undo(Person person) throws IOException {
		Undo undo = person.undo;
		person.undo = null;
		assertTrue(undo.record.undo(person.library.store().folder()));
		person.text = undo.text;
		if (person.passed) {
			// An answer to what they shared may know more than is here now.
			person.text.known.add(++events);
		}
		person.last = undo.last;
		person.lacks = undo.lacks;
		person.acts.clear();
		person.acts.addAll(undo.acts);
		++undos;
	}

	// kept: whether the app got to its record of what was shared.
	private Sent send(Person person, boolean ticked, boolean kept)
			throws IOException {
		person.store();
		Text text = new Text(person.text);
		if (!ticked && text.more != null) {
			text.left.add(text.more);
			text.more = null;
		}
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
			return new Sent(text, null, null);
		}
		// Who went back to an earlier ZIP sends that one.
		Set<Integer> was = made.putIfAbsent(record.ids().get(0),
				new HashSet<>(text.known));
		if (was != null) {
			text.known.clear();
			text.known.addAll(was);
		}
		if (person.lacks && !record.ids().contains(ZipOrigin.PART)) {
			// What is missing from it would be deleted at somebody's.
			++untold;
		}
		person.passed = true;
		if (kept) {
			new ZipRecord(WALK, record.zip(), record.newest(),
					person.time + person.off, record.files(),
					record.texts(), record.ids()).keepBeside(person.library.store().folder(), true);
		}
		try (ZipFile file = new ZipFile(zip)) {
			for (ZipEntry entry : Collections.list(file.entries())) {
				if (entry.getName().endsWith(ZipOrigin.FILE)) {
					return new Sent(text, new String(file
							.getInputStream(entry).readAllBytes(),
							StandardCharsets.UTF_8), null);
				}
			}
		}
		throw new AssertionError("it does not say what it is");
	}

	// opened: when it was read, by the clock of then.
	private void take(Person person, Sent sent, long opened)
			throws Exception {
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
				opened, zip.files(), zip.texts(), zip.ids());
		File state = person.library.store().folder();
		if (person.text == null) {
			person.text = new Text(sent.text);
			person.store();
			assertTrue(record.keep(state));
			person.last = record;
			person.lacks = record.ids().contains(ZipOrigin.PART);
			return;
		}
		person.store();
		ZipRecord came = zip.find(person.library.store(),
				person.library.files());
		if (came == null) {
			++unknown;
			return;
		} else if (zip.age(came) == ZipRecord.Age.SAME) {
			if (!zip.ids().isEmpty() &&
					(person.last == null || !person.last.files().entrySet()
							.containsAll(zip.files().entrySet())) &&
					differs(person, sent.text)) {
				++untrueSame;
				tell("up to date", person, sent);
			}
			return;
		}
		++answers;
		ZipUpdate update = ZipUpdate.of(person.library.store(),
				person.library.files(), came, zip, BuiltinNames.ALL);
		Text mine = person.text;
		boolean loses = loses(update, mine, sent.text, null);
		boolean older = zip.isOlder(state, came);
		if (older) {
			olderLost += loses(update, mine, sent.text, person.acts) ? 1 : 0;
		} else if (!zip.ids().isEmpty() && loses(update, mine, sent.text,
				person.last != null && isAs(mine, person.last, zip) ? person.own
						: null)) {
			tell("lost", person, sent);
		}
		if (!zip.ids().isEmpty() && sent.text.known.containsAll(mine.known) &&
				!came.ids().isEmpty() && (isHere(update, "main.frag") ||
						came.files().containsKey("more.txt") &&
								sent.text.more != null &&
								isHere(update, "more.txt") &&
								!sent.text.left.contains(mine.more) &&
								!mine.left.contains(sent.text.more))) {
			++untrueChanged;
			tell("changed here " + update.files(), person, sent);
		}
		if (!zip.ids().isEmpty() && mine.more != null &&
				more(update, mine) == null &&
				sent.text.left.contains(mine.more) &&
				!sent.text.deleted.contains(mine.more)) {
			++leftGone;
			tell("a file not ticked goes", person, sent);
		}
		if (isHere(update, "more.txt") && sent.text.left.contains(mine.more)) {
			++leftStays;
		}
		Map<String, byte[]> after = update.merged().files();
		byte[] stays = after.get("more.txt");
		if (stays != null && ZipUpdate.isWhole(stays)) {
			// In neither ZIP, so it is not read.
			stays = bytes(mine.more);
		}
		if (update.merged().clashes().isEmpty() &&
				(isHere(update, "main.frag") && Arrays.equals(after.get(
						"main.frag"), sent.text.bytes()) ||
						isHere(update, "more.txt") && (!Arrays.equals(stays,
								bytes(mine.more)) || Arrays.equals(stays,
								bytes(sent.text.more))))) {
			++untrueStays;
			tell("stays " + update.files(), person, sent);
		}
		if (older) {
			++olders;
		} else if (!zip.ids().isEmpty() && person.last != null &&
				isAs(mine, person.last, zip)) {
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
		Set<String> acts = new HashSet<>(person.acts);
		Text merged = new Text(mine);
		merged.known.addAll(sent.text.known);
		if (older || loses) {
			// The folder goes back to what others went on from.
			merged.known.add(++events);
		}
		merged.deleted.addAll(sent.text.deleted);
		merged.left.addAll(sent.text.left);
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
					person.acts.add(line);
				}
			}
			person.acts.add(mine.more);
			person.acts.add(sent.text.more);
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
		person.undo = new Undo(mine, person.last, acts, record,
				person.lacks);
		person.lacks |= record.ids().contains(ZipOrigin.PART);
		person.passed = false;
		person.text = merged;
		assertTrue(record.keepBeside(state, false));
		person.last = record;
	}

	private static byte[] bytes(String text) {
		return text == null ? null : text.getBytes(StandardCharsets.UTF_8);
	}

	private static boolean isHere(ZipUpdate update, String file) {
		LibraryUpdate.State state = update.files().get(file);
		return state == LibraryUpdate.State.KEPT ||
				state == LibraryUpdate.State.MERGED;
	}

	// Whether something in the folder is neither as in the ZIP nor the user's.
	private static boolean differs(Person person, Text theirs) {
		Set<String> all = new HashSet<>(person.text.lines);
		all.addAll(theirs.lines);
		for (String line : all) {
			if (person.text.lines.contains(line) != theirs.lines.contains(
					line) && !person.acts.contains(line)) {
				return true;
			}
		}
		return theirs.more != null && !theirs.more.equals(person.text.more) &&
				!person.acts.contains(person.text.more) &&
				!person.acts.contains(theirs.more);
	}

	private void tell(String what, Person person, Sent sent) {
		if (first == null || !first.contains(what.split(" \\{")[0])) {
			first = (first == null ? "" : first + "\n") + what + "\nhere " + person.text.lines + " " +
					person.text.more + "\nzip " + sent.text.lines + " " +
					sent.text.more + "\nlast " + (person.last == null ? null
					: person.last.ids() + new String(person.last.texts().get(
							"main.frag"), StandardCharsets.UTF_8)
							.replace('\n', ',')) + "\nsays " + sent.says;
		}
	}

	// The other file as the update leaves it.
	private static String more(ZipUpdate update, Text mine) {
		LibraryUpdate.State state = update.files().get("more.txt");
		return state == null || state == LibraryUpdate.State.KEPT ? mine.more
				: state == LibraryUpdate.State.GOES ? null
				: new String(update.merged().files().get("more.txt"),
						StandardCharsets.UTF_8);
	}

	// Whether nobody wrote since last came, but in a file that zip leaves out:
	// that one stays, whoever wrote in it.
	private static boolean isAs(Text text, ZipRecord last, ZipRecord zip) {
		byte[] more = zip.ids().contains(ZipOrigin.PART) &&
				!zip.files().containsKey("more.txt") ? null
				: last.texts().get("more.txt");
		return Arrays.equals(text.bytes(), last.texts().get("main.frag")) &&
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

	private Sent byHand(Random random, Sent of, int values) {
		Text text = new Text(of.text);
		if (of.was != null && random.nextInt(3) == 0) {
			// Back to what it was made from.
			for (String line : of.was.text.lines) {
				if (!text.lines.contains(line)) {
					changed(text, line);
				}
			}
			for (String line : text.lines) {
				if (!of.was.text.lines.contains(line)) {
					changed(text, line);
				}
			}
			text.lines.clear();
			text.lines.addAll(of.was.text.lines);
		} else {
			edit(random, text, values, 8);
		}
		return new Sent(text, of.says, of);
	}

	// by hand: how often a ZIP was changed on a computer, its file left in;
	// silent: how often without that file. hard: the fewest records are kept,
	// the clock jumps, something happens between reading a ZIP and its update,
	// and the other file comes later and is left out more often.
	private String run(int runs, int values, double copies, double byHand,
			double silent, boolean hard) throws Exception {
		ZipRecord.most = hard ? 1 : most;
		answers = asked = lost = undone = unknown = silentAnswers =
				silentLost = beforeLost = untouched = othersLost =
				untrueSame = untrueChanged = leftGone = olderLost = olders =
				undos = untold = leftStays = untrueStays = 0;
		first = null;
		for (int seed = 0; seed < runs; ++seed) {
			Random random = new Random(seed);
			List<Person> people = new ArrayList<>();
			for (int i = 0; i < 4; ++i) {
				// Some only receive, and share what they have.
				people.add(new Person(random.nextInt(3) > 0));
			}
			Text first = new Text();
			for (int i = 0; i < 10; ++i) {
				first.lines.add("float v" + i + " = 0.0;");
			}
			// Else everybody has the other file from the start.
			first.more = hard ? null : "more\n";
			people.get(0).text = first;
			List<List<String>> seen = new ArrayList<>();
			List<Sent> sent = new ArrayList<>();
			for (int step = 0; step < (hard ? 100 : 50); ++step) {
				Person person = people.get(random.nextInt(4));
				int what = random.nextInt(10);
				if (hard && random.nextInt(3) == 0) {
					// An hour or less to either side.
					person.off = random.nextInt(7_200_000) - 3_600_000;
				}
				if (person.undo != null && random.nextInt(6) == 0) {
					undo(person);
				} else if (what < 4 && person.text != null && person.writes) {
					person.undo = null;
					Set<String> was = new HashSet<>(person.text.lines);
					was.add(person.text.more);
					if (random.nextDouble() < copies && !seen.isEmpty()) {
						copy(random, person.text, seen.get(random.nextInt(
								seen.size())));
					} else {
						edit(random, person.text, values, hard ? 3 : 8);
						for (String line : person.text.lines) {
							if (!was.contains(line)) {
								person.own.add(line);
							}
						}
						if (!was.contains(person.text.more)) {
							person.own.add(person.text.more);
						}
					}
					Set<String> is = new HashSet<>(person.text.lines);
					is.add(person.text.more);
					for (String line : was) {
						if (!is.contains(line)) {
							person.acts.add(line);
						}
					}
					is.removeAll(was);
					person.acts.addAll(is);
				} else if (what < 7 && person.text != null) {
					Sent one;
					// One with a state says nothing and has no record.
					boolean state = false;
					if (random.nextDouble() < byHand && !sent.isEmpty()) {
						// One of the last again and again, its file left in.
						one = byHand(random, sent.get(Math.max(0, sent.size() -
								1 - random.nextInt(2))), values);
					} else {
						state = random.nextInt(10) == 0;
						one = send(person, random.nextInt(hard ? 2 : 3) > 0, !state &&
								random.nextInt(10) > 0);
					}
					if (state || random.nextDouble() < silent) {
						// Nor does it say that a file was not ticked.
						Text text = new Text(one.text);
						text.deleted.addAll(text.left);
						text.left.clear();
						one = new Sent(text, null, null);
					}
					seen.add(one.text.lines);
					sent.add(one);
				} else if (!sent.isEmpty()) {
					boolean waits = person.open != null;
					if (!waits) {
						// Also an old one, and one's own.
						person.open = sent.get(Math.max(0, sent.size() - 1 -
								random.nextInt(4)));
						person.opened = (person.time += 2000) + person.off;
					}
					if (waits || !hard || random.nextBoolean()) {
						take(person, person.open, person.opened);
						person.open = null;
					}
				}
			}
		}
		return "MODEL values " + values + " copies " + copies + " by hand " +
				byHand + " silent " + silent + " hard " + hard + ": answers " + answers +
				" asked " + asked + " unknown " + unknown + " undone " + undone +
				" lost " + (lost - silentLost) + " of " +
				(answers - silentAnswers) + " with ids, " + silentLost +
				" of " + silentAnswers + " without, before " + beforeLost +
				", others' " + othersLost + " of " + untouched +
				" untouched, untrue: up to date " + untrueSame +
				", changed " + untrueChanged + ", stays " + untrueStays +
				" (not ticked " + leftStays + ")" + ", not ticked and gone " +
				leftGone + ", older " + olders + " of them lost " + olderLost +
				", undone by Undo " + undos + ", part untold " + untold;
	}

	@Test
	public void nothingGoesWithoutAQuestion() throws Exception {
		int runs = 40;
		int failed = 0;
		for (double copies : new double[]{0, 0.25}) {
			for (double[] kind : new double[][]{{0, 0, 0}, {0.3, 0, 0},
					{0, 0.3, 0}, {0, 0, 1}, {0.3, 0, 1}}) {
				String said = run(runs, 0, copies, kind[0], kind[1],
						kind[2] > 0);
				System.out.println(said + (first != null ? "\n" + first : ""));
				failed += lost - silentLost + untrueSame + untrueChanged +
						untrueStays + leftGone + untold +
						Math.max(0, silentLost - beforeLost);
			}
		}
		assertEquals(0, failed);
	}
}
