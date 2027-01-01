package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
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
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import de.markusfisch.android.shadereditor.project.LibraryUpdate.State;

/**
 * A folder that was shared as a ZIP knows that ZIP when it comes back, also
 * changed by somebody, and no answer writes over what the user changed.
 */
@RunWith(RobolectricTestRunner.class)
public class SharedZipTest {
	// A day before, as the times of a ZIP are only good to two seconds.
	private static final long FIRST = System.currentTimeMillis() -
			86_400_000L;
	private static final String MAIN = """
			precision mediump float;
			uniform vec2 resolution;
			#include "sea.glsl"
			float one = 1.0;
			float two = 2.0;
			float three = 3.0;
			float four = 4.0;
			float five = 5.0;
			void main() {
				vec2 at = gl_FragCoord.xy / resolution;
				gl_FragColor = vec4(at, sea(one), two + three + four + five);
			}
			""";
	private static final String SEA = "float sea(float x) { return x; }\n";

	private static final class Killed extends Error {
	}

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final Runnable stepped = StateFile.stepped;
	private Library library;
	private File shared;
	private int shares;
	// What the ZIP says that an answer is made from, or null.
	private String from;

	@Before
	public void setUp() throws IOException {
		library = new Library(temp.newFolder("root"), temp.newFolder("app"));
		shared = temp.newFolder("share");
		write("Walk/main.frag", MAIN);
		write("Walk/sea.glsl", SEA);
		write("Walk/notes.txt", "mine alone\n");
	}

	@After
	public void goOn() {
		StateFile.stepped = stepped;
	}

	@Test
	public void sharedAndOpenedAgainItIsUpToDate() throws Exception {
		File zip = share("Walk");
		assertTrue(find(read(zip)).same());
		assertEquals(path("Walk/main.frag"), find(read(zip)).runs());
		// What was changed here since is newer than the ZIP.
		write("Walk/main.frag", change("one", "9.0"));
		assertTrue(find(read(zip)).same());
	}

	@Test
	public void beforeItIsSharedItIsNotKnown() throws Exception {
		assertNull(find(answer("Walk", Map.of())));
		share("Walk");
		assertNotNull(find(answer("Walk", Map.of("Walk/sea.glsl", "s\n"))));
	}

	@Test
	public void whatWasChangedThereComesAndUndoTakesItBack()
			throws Exception {
		share("Walk");
		Map<String, String> before = all();
		Unzip zip = answer("Walk", Map.of("Walk/main.frag",
				change("five", "6.0"), "Walk/new.glsl", "n\n"));
		ZipFound found = find(zip);
		// The file that was not in the ZIP is the user's, not deleted there.
		assertEquals(Map.of("main.frag", State.CHANGES, "new.glsl", State.NEW,
				"notes.txt", State.KEPT), found.update().files());
		ZipWriting writing = update(zip, found);
		assertEquals(change("five", "6.0"), text("Walk/main.frag"));
		assertEquals("mine alone\n", text("Walk/notes.txt"));
		assertTrue(find(zip).same());
		assertNull(writing.undo(library.files(), library.store()));
		assertEquals(before, all());
	}

	@Test
	public void whatWasChangedHereStays() throws Exception {
		share("Walk");
		write("Walk/sea.glsl", SEA + "// mine\n");
		assertEquals(Map.of("main.frag", State.CHANGES, "sea.glsl",
				State.KEPT, "notes.txt", State.KEPT), find(answer("Walk",
				Map.of("Walk/main.frag", change("five", "6.0")))).update()
				.files());
	}

	@Test
	public void bothInOtherPlacesComeTogetherInTheSameTheyAreAsked()
			throws Exception {
		share("Walk");
		write("Walk/main.frag", change("one", "9.0"));
		Unzip zip = answer("Walk", Map.of("Walk/main.frag",
				change("five", "6.0")));
		update(zip, find(zip));
		assertEquals(change("one", "9.0").replace("5.0", "6.0"),
				text("Walk/main.frag"));

		ZipFound found = find(answer("Walk", Map.of("Walk/main.frag",
				change("one", "8.0"))));
		assertEquals("main.frag", found.open().file());
	}

	// It came in the author's ZIP, was changed here, and shared.
	@Test
	public void theAuthorsNextIsComparedWithTheAuthorsLast()
			throws Exception {
		unpackTide();
		write("Tide/main.frag", change("one", "9.0"));
		share("Tide");
		from = null;
		Unzip next = answer("Tide", Map.of("Tide/main.frag",
				change("five", "6.0"), "Tide/extra.glsl", "e2\n"));
		ZipFound found = find(next);
		assertEquals(Map.of("main.frag", State.MERGED, "extra.glsl",
				State.CHANGES), found.update().files());
		assertTrue(found.clashes().isEmpty());
		update(next, found);
		assertEquals(change("one", "9.0").replace("5.0", "6.0"),
				text("Tide/main.frag"));
	}

	@Test
	public void aFriendsAnswerIsComparedWithWhatTheyGotThenTheAuthorsNext()
			throws Exception {
		unpackTide();
		String mine = change("one", "9.0");
		write("Tide/main.frag", mine);
		share("Tide");
		// extra.glsl was not sent, and the same place may change again.
		String friends = mine.replace("9.0", "8.0").replace("5.0", "6.0");
		Unzip answer = zip("Tide.zip", FIRST + 9_000, Map.of(
				"Tide/main.frag", friends, "Tide/sea.glsl", SEA,
				"Tide/" + ZipOrigin.FILE, from));
		ZipFound found = find(answer);
		assertEquals(Map.of("main.frag", State.CHANGES, "extra.glsl",
				State.KEPT), found.update().files());
		ZipWriting writing = update(answer, found);
		assertEquals(friends, text("Tide/main.frag"));
		// The author knows of neither, and the ZIP does not say so.
		from = null;
		Unzip next = answer("Tide", Map.of("Tide/main.frag",
				change("three", "4.5"), "Tide/extra.glsl", "e\n"));
		found = find(next);
		// As ever without a word: of the last received, the friend's.
		assertEquals(Map.of("main.frag", State.CHANGES),
				found.update().files());
		assertNull(writing.undo(library.files(), library.store()));
		assertEquals(mine, text("Tide/main.frag"));
	}

	// The author's ZIP has the name of the user's, and theirs had another.
	@Test
	public void theNameDoesNotChooseWhatItIsComparedWith() throws Exception {
		unpackTide();
		write("Tide/main.frag", change("one", "9.0"));
		share("Tide", "Walk");
		Unzip next = zip("Walk.zip", FIRST + 9_000, Map.of("Tide/main.frag",
				change("five", "6.0"), "Tide/sea.glsl", SEA,
				"Tide/extra.glsl", "e\n"));
		assertEquals(Map.of("main.frag", State.MERGED),
				find(next).update().files());
	}

	@Test
	public void sharedTwiceBothAnswersAreKnown() throws Exception {
		File first = share("Walk");
		write("Walk/main.frag", change("one", "9.0"));
		File second = share("Walk");
		assertTrue(find(read(first)).same());
		assertTrue(find(read(second)).same());
		from = says(first);
		// Of the first: what was changed here in between stays.
		ZipFound found = find(answer("Walk", Map.of("Walk/main.frag",
				change("five", "6.0"))));
		assertEquals(State.MERGED, found.update().files().get("main.frag"));
		assertTrue(found.clashes().isEmpty());
		// Of the second.
		from = says(second);
		assertEquals(State.CHANGES, find(answer("Walk", Map.of(
				"Walk/main.frag", change("one", "9.0").replace("5.0", "6.0"))))
				.update().files().get("main.frag"));
		// The same once more is one.
		share("Walk");
		assertEquals(2, records());
	}

	// A chooser that was put away: nobody has that ZIP.
	@Test
	public void oneNobodyGotDoesNoHarm() throws Exception {
		File first = share("Walk");
		write("Walk/main.frag", change("one", "9.0"));
		share("Walk");
		from = says(first);
		Unzip zip = answer("Walk", Map.of("Walk/main.frag",
				change("five", "6.0")));
		update(zip, find(zip));
		assertEquals(change("one", "9.0").replace("5.0", "6.0"),
				text("Walk/main.frag"));
	}

	@Test
	public void aRenamedFolderIsFoundAndBothItsNames() throws Exception {
		share("Walk");
		write("Walk/main.frag", change("one", "9.0"));
		share("Walk");
		rename("Walk", "Stroll");
		assertEquals(2, records());
		Map<String, String> change = Map.of("Walk/main.frag",
				change("five", "6.0"));
		assertEquals(path("Stroll"), find(answer("Walk", change)).folder());
		share("Stroll");
		assertEquals(path("Stroll"), find(answer("Walk", change)).folder());
		assertEquals(path("Stroll"), find(zip("Stroll.zip", FIRST + 9_000,
				Map.of("Stroll/main.frag", change("five", "6.0"),
						"Stroll/sea.glsl", SEA))).folder());
		Library.remove(new File(library.folder(), "Stroll"));
		library.store().kept().follow(new Journal.Move(path("Stroll"), null));
		assertEquals(0, records());
	}

	@Test
	public void aRecordThatCannotBeWrittenStopsNothing() throws Exception {
		File kept = new File(library.store().folder(), "unzipped");
		assertTrue(kept.getParentFile().isDirectory() ||
				kept.getParentFile().mkdirs());
		assertTrue(kept.createNewFile());
		File zip = share("Walk");
		assertTrue(zip.isFile());
		assertNull(find(read(zip)));
		assertTrue(kept.delete());
		// Nor does a ZIP that went meanwhile.
		Sharing.discard(zip);
		keep(zip);
		assertEquals(0, records());
	}

	@Test
	public void aProcessThatEndsInBetweenLeavesAllOfItOrNone()
			throws Exception {
		File zip = pack("Walk", "Walk");
		assertNull(find(read(zip)));
		for (int steps = 0; steps < 3; ++steps) {
			int[] left = {steps};
			StateFile.stepped = () -> {
				if (left[0]-- == 0) {
					throw new Killed();
				}
			};
			assertThrows(Killed.class, () -> keep(zip));
			StateFile.stepped = stepped;
			ZipFound found = find(read(zip));
			assertEquals(steps == 2, found != null);
			assertTrue(found == null || found.same());
		}
	}

	// Cut off anywhere, the next start ends it, and no record is lost.
	@Test
	public void anAnswerCutOffIsFinished() throws Exception {
		share("Walk");
		Unzip zip = answer("Walk", Map.of("Walk/main.frag",
				change("five", "6.0")));
		Map<String, String> before = all();
		boolean done = false;
		for (int steps = 0; !done; ++steps) {
			ZipFound found = find(zip);
			ZipWriting writing = ready(zip, found);
			int[] left = {steps};
			StateFile.stepped = () -> {
				if (left[0]-- == 0) {
					throw new Killed();
				}
			};
			try {
				assertNull(writing.write(library.files(), library.store()));
				done = true;
			} catch (Killed e) {
				StateFile.stepped = stepped;
				assertNull(ZipWriting.resume(updating(), stores(), null));
			}
			StateFile.stepped = stepped;
			if (find(zip).same()) {
				assertEquals(change("five", "6.0"), text("Walk/main.frag"));
				assertEquals(2, records());
				restore(before);
			} else {
				assertEquals(before, all());
			}
		}
		assertFalse(new File(updating(), "plan").exists());
	}

	// Puts the folder and its records as they were.
	private void restore(Map<String, String> before) throws IOException {
		for (String path : all().keySet()) {
			if (!before.containsKey(path)) {
				Files.delete(new File(path).toPath());
			}
		}
		for (Map.Entry<String, String> file : before.entrySet()) {
			Files.write(new File(file.getKey()).toPath(), file.getValue()
					.getBytes(StandardCharsets.ISO_8859_1));
		}
	}

	// A shader of one file in the library's top reads beside it: that ZIP is
	// of no folder.
	@Test
	public void whatIsOfNoOneFolderIsNotKept() throws Exception {
		write("lone.frag", MAIN);
		write("sea.glsl", SEA);
		keep(pack(sharing("lone.frag"), "lone"));
		assertEquals(0, records());
	}

	// By hand, or from an app that does not say it: its folder received none,
	// and nobody knows which of those it was shared as that is made from.
	@Test
	public void withoutAWordAllThatDiffersFromWhatWasSharedIsAsked()
			throws Exception {
		share("Walk");
		from = null;
		assertTrue(find(answer("Walk", Map.of())).same());
		ZipFound found = find(answer("Walk", Map.of("Walk/main.frag",
				change("five", "6.0"))));
		assertEquals("main.frag", found.open().file());
		write("Walk/main.frag", change("one", "9.0"));
		assertEquals("main.frag", find(answer("Walk", Map.of(
				"Walk/sea.glsl", "s\n"))).open().file());
	}

	// As before there were ids: of the last it received, not of a sharing,
	// not of an older one, and Undo brings back the one before.
	@Test
	public void withoutAWordItIsOfTheLastTheFolderReceived()
			throws Exception {
		unpackTide();
		Unzip second = zip("Tide.zip", FIRST + 10_000, Map.of("Tide/main.frag",
				change("five", "6.0"), "Tide/sea.glsl", SEA, "Tide/extra.glsl",
				"e\n"));
		ZipWriting writing = update(second, find(second));
		for (int i = 0; i < 9; ++i) {
			write("Tide/main.frag", change("five", "8." + i));
			share("Tide");
		}
		// The newest 7, and the two it received.
		assertEquals(9, records());
		write("Tide/main.frag", change("five", "6.0"));
		Unzip third = zip("Tide.zip", FIRST + 20_000, Map.of("Tide/main.frag",
				change("five", "7.0"), "Tide/sea.glsl", SEA, "Tide/extra.glsl",
				"e\n"));
		assertEquals(second.record().files(), find(third).came().files());
		assertEquals(Map.of("main.frag", State.CHANGES),
				find(third).update().files());
		// The first again is an older one, not one that is known.
		Unzip first = zip("Tide.zip", FIRST, Map.of("Tide/main.frag", MAIN,
				"Tide/sea.glsl", SEA, "Tide/extra.glsl", "e\n"));
		assertFalse(find(first).same());
		assertTrue(find(first).older());
		assertNull(writing.undo(library.files(), library.store()));
		assertTrue(find(first).same());
	}

	// The user's line, which the author took one of two of by hand.
	@Test
	public void whatTheAuthorTypedIsNoWordOfTheUsersZip() throws Exception {
		unpackTide();
		write("Tide/main.frag", change("one", "9.0").replace("5.0", "7.0"));
		share("Tide");
		from = null;
		for (String one : new String[]{"1.0", "3.5"}) {
			Unzip zip = answer("Tide", Map.of("Tide/main.frag",
					change("five", "7.0").replace("one = 1.0", "one = " + one),
					"Tide/extra.glsl", "e\n"));
			ZipFound found = find(zip);
			assertEquals(one.equals("1.0"), found.clashes().isEmpty());
			if (found.clashes().isEmpty()) {
				update(zip, found);
			}
		}
		assertTrue(text("Tide/main.frag").contains("one = 9.0"));
	}

	@Test
	public void aZipOfAnotherNameIsFoundByWhatItSays() throws Exception {
		share("Walk", "Main");
		assertEquals(path("Walk"), find(zip("Walk 2.zip", FIRST + 9_000,
				Map.of("Walk/main.frag", "void main() {}\n", "Walk/" +
						ZipOrigin.FILE, from))).folder());
		// As the Mac packs what it unpacked.
		ZipFound found = find(zip("Walk 2.zip", FIRST + 9_000, Map.of(
				"Walk/Walk/main.frag", change("five", "6.0"),
				"Walk/Walk/sea.glsl", SEA, "Walk/Walk/" + ZipOrigin.FILE, from,
				"Walk/.shadereditor/library.txt", "format\t1\n")));
		assertEquals(Map.of("main.frag", State.CHANGES, "notes.txt",
				State.KEPT), found.update().files());
	}

	@Test
	public void aShaderInAGroupIsKnownByItself() throws Exception {
		write("Mine/Walk/main.frag", MAIN);
		write("Mine/Walk/sea.glsl", SEA);
		File zip = pack(sharing("Mine/Walk/main.frag"), "Walk");
		keep(zip);
		ZipFound found = find(read(zip));
		assertTrue(found.same());
		assertEquals(path("Mine/Walk"), found.folder());
		assertEquals(path("Mine/Walk/main.frag"), found.runs());
	}

	// It says what it was made from, and that is nothing known here.
	@Test
	public void whatSharesNothingKnownIsAskedWhereSomebodyWrote()
			throws Exception {
		unpackTide();
		// Passed on as it came, without extra.glsl: nobody wrote.
		share("Tide");
		share("Walk");
		for (String part : new String[]{"\npart", ""}) {
			// Left out of it, or deleted from it.
			from = "0123456789abcdef".repeat(2) + part;
			assertEquals(Map.of("main.frag", State.CHANGES, "extra.glsl",
					part.isEmpty() ? State.GOES : State.KEPT), find(answer(
					"Tide", Map.of("Tide/main.frag", change("five", "6.0"))))
					.update().files());
		}
		write("Tide/main.frag", change("one", "9.0"));
		for (String folder : new String[]{"Tide", "Walk"}) {
			ZipFound found = find(answer(folder, Map.of(folder + "/main.frag",
					change("five", "6.0"))));
			assertEquals("main.frag", found.open().file());
			assertEquals(1, found.clashes().size());
		}
	}

	@Test
	public void theSameSharedAgainIsOneAndAfterAChangeAndBackTwo()
			throws Exception {
		share("Walk");
		String first = from;
		share("Walk");
		assertEquals(first, from);
		assertEquals(1, records());
		write("Walk/main.frag", change("one", "9.0"));
		share("Walk");
		write("Walk/main.frag", MAIN);
		share("Walk");
		assertEquals(3, records());
		// Only ids, the newest 64.
		for (int i = 0; i < 30; ++i) {
			write("Walk/main.frag", change("one", i + ".5"));
			share("Walk");
		}
		String[] lines = from.split("\n");
		// With the line that its notes.txt was left out.
		assertEquals(36, lines.length);
		assertEquals(first.split("\n")[2], lines[34]);
		assertEquals(8, records());
		from = first;
		assertEquals(path("Walk"), find(answer("Walk", Map.of(
				"Walk/main.frag", change("five", "6.0")))).folder());
	}

	@Test
	public void fourMebibytesAreTheMostOfAFolder() throws Exception {
		for (int i = 0; i < 6; ++i) {
			write("Walk/main.frag", MAIN + "// " + i + "x".repeat(1_000_000));
			share("Walk");
		}
		assertEquals(4, records());
	}

	@Test
	public void aNewFolderHasNothingOfOneThatWent() throws Exception {
		share("Walk");
		Library.remove(new File(library.folder(), "Walk"));
		Unzip zip = zip("Walk.zip", FIRST, Map.of("Walk/main.frag", MAIN));
		unpack(zip);
		assertEquals(1, records());
	}

	// An author who works on a computer and packs again and again: each has
	// the ids of a ZIP nobody here had.
	@Test
	public void oneChangedByHandAgainAndAgainAsksNothingWhereNobodyWrote()
			throws Exception {
		from = "0123456789abcdef".repeat(2);
		assertEquals(path("Walk 2"), unpack(answer("Walk", Map.of())));
		Library.remove(new File(library.folder(), "Walk"));
		write("Walk 2/notes.txt", "mine beside\n");
		for (String one : new String[]{"2.0", "3.0", "4.0"}) {
			Unzip next = answer("Walk", Map.of("Walk/main.frag",
					change("one", one)));
			ZipFound found = find(next);
			assertEquals(Map.of("main.frag", State.CHANGES, "notes.txt",
					State.KEPT), found.update().files());
			assertTrue(found.clashes().isEmpty());
			update(next, found);
			assertTrue(find(next).same());
		}
		assertEquals(change("one", "4.0"), text("Walk 2/main.frag"));
		// Once a word of the user's is in there, all that differs is asked.
		write("Walk 2/main.frag", change("one", "4.0").replace("5.0", "6.0"));
		Unzip next = answer("Walk", Map.of("Walk/main.frag",
				change("one", "4.5")));
		assertEquals("main.frag", find(next).open().file());
	}

	// The same of a ZIP that is known here: what both came from is the base.
	@Test
	public void oneChangedByHandMergesWithTheUsersWhereItsFirstIsKnown()
			throws Exception {
		File first = pack("Walk", "Walk");
		library = new Library(temp.newFolder(), temp.newFolder());
		assertEquals(path("Walk"), unpack(read(first)));
		Unzip next = answer("Walk", Map.of("Walk/main.frag",
				change("one", "2.0")));
		update(next, find(next));
		next = answer("Walk", Map.of("Walk/main.frag", change("one", "3.0")));
		// Untouched: no conflict, though both changed the line.
		assertEquals(Map.of("main.frag", State.CHANGES),
				find(next).update().files());
		assertTrue(find(next).clashes().isEmpty());
		update(next, find(next));
		write("Walk/main.frag", change("one", "3.0").replace("5.0", "6.0"));
		ZipFound found = find(answer("Walk", Map.of("Walk/main.frag",
				change("one", "3.0").replace("three = 3.0", "three = 3.5"))));
		assertEquals(Map.of("main.frag", State.MERGED),
				found.update().files());
		assertTrue(found.clashes().isEmpty());
		// What came with the last one counts as the user's now.
		assertEquals("main.frag", find(answer("Walk", Map.of(
				"Walk/main.frag", change("one", "4.0")))).open().file());
	}

	// The user's word went out and came back in what was received.
	@Test
	public void whereItWasSharedTheLastReceivedIsNotTheBase()
			throws Exception {
		unpackTide();
		write("Tide/main.frag", change("one", "9.0"));
		share("Tide");
		for (int i = 0; i < 9; ++i) {
			Unzip next = answer("Tide", Map.of("Tide/main.frag",
					change("one", "9.0").replace("5.0", "5." + i)));
			ZipFound found = find(next);
			if (!found.same()) {
				write("Tide/main.frag", change("one", "9.0"));
				update(next, find(next));
			}
		}
		from = "0123456789abcdef".repeat(2);
		assertEquals("main.frag", find(answer("Tide", Map.of(
				"Tide/main.frag", change("two", "7.0")))).open().file());
	}

	// As any hidden file, and then it says nothing.
	@Test
	public void aLargeFileOfIdsIsSkipped() throws Exception {
		share("Walk");
		from += "x".repeat(2_000_000);
		ZipFound found = find(answer("Walk", Map.of("Walk/main.frag",
				change("five", "6.0"))));
		assertEquals("main.frag", found.open().file());
	}

	// The friend took back what the user had changed, on purpose.
	@Test
	public void anAnswerWithTheFirstTextIsAnAnswer() throws Exception {
		share("Walk");
		write("Walk/main.frag", change("one", "9.0"));
		share("Walk");
		Unzip zip = answer("Walk", Map.of());
		ZipFound found = find(zip);
		assertEquals(State.CHANGES, found.update().files().get("main.frag"));
		update(zip, found);
		assertEquals(MAIN, text("Walk/main.frag"));
		assertTrue(find(zip).same());
	}

	// By hand nothing tells two friends' ZIPs from one changed twice.
	@Test
	public void oneChangedByHandAfterAnotherTakesItsPlace() throws Exception {
		share("Walk");
		Unzip one = answer("Walk", Map.of("Walk/main.frag",
				change("one", "9.0")));
		update(one, find(one));
		ZipFound found = find(answer("Walk", Map.of("Walk/main.frag",
				change("one", "8.0"))));
		assertEquals(Map.of("main.frag", State.CHANGES, "notes.txt",
				State.KEPT), found.update().files());
		// With a word of the user's in there it is the sharing again.
		write("Walk/main.frag", change("one", "9.0").replace("2.0", "2.5"));
		assertEquals(Map.of("main.frag", State.MERGED, "notes.txt",
				State.KEPT), find(answer("Walk", Map.of("Walk/main.frag",
				change("five", "6.0")))).update().files());
		assertEquals("main.frag", find(answer("Walk", Map.of(
				"Walk/main.frag", change("one", "8.0")))).open().file());
	}

	// The friend's answer to the second, whose record went: the first held a
	// file of the user's that the second was sent without.
	@Test
	public void aFileLeftOutOfALaterOneIsNotDeletedByTheAnswer()
			throws Exception {
		for (int later : new int[]{0, 7}) {
			String folder = "Walk" + later;
			write(folder + "/main.frag", MAIN);
			write(folder + "/sea.glsl", SEA);
			write(folder + "/extra.txt", "my own\n");
			keep(pack(sharing(folder + "/main.frag"), folder,
					List.of(folder + "/extra.txt")));
			write(folder + "/main.frag", change("one", "2.0"));
			File second = pack(folder, folder);
			String says = from;
			if (later > 0) {
				keep(second);
			}
			for (int i = 0; i < later; ++i) {
				write(folder + "/main.frag", change("one", "3." + i));
				share(folder);
			}
			from = says;
			ZipFound found = find(answer(folder, Map.of(folder + "/main.frag",
					change("one", "2.0").replace("5.0", "6.0"))));
			assertEquals(State.KEPT, found.update().files().get("extra.txt"));
			assertEquals(later == 0, found.clashes().isEmpty());
		}
	}

	@Test
	public void theNextShaderOfAFolderDoesNotDeleteTheOneBefore()
			throws Exception {
		write("Both/a.frag", MAIN);
		write("Both/b.frag", MAIN.replace("two", "zwei"));
		write("Both/sea.glsl", SEA);
		File a = pack(sharing("Both/a.frag"), "a");
		keep(a);
		File b = pack(sharing("Both/b.frag"), "b");
		library = new Library(temp.newFolder(), temp.newFolder());
		assertEquals(path("Both"), unpack(read(a)));
		assertEquals(Map.of("a.frag", State.KEPT, "b.frag", State.NEW),
				find(read(b)).update().files());
	}

	// A friend has all of it, and then one comes without a file: also if they
	// pass it on, nobody's goes. By a ZIP of the whole folder it goes.
	@Test
	public void aFileNotTickedStaysAlsoWithAFriend() throws Exception {
		assertTrue(new File(library.folder(), "Walk/notes.txt").delete());
		write("Walk/extra.txt", "e\n");
		File all = pack(sharing("Walk/main.frag"), "Walk",
				List.of("Walk/extra.txt"));
		keep(all);
		assertFalse(from.contains("part"));
		File part = share("Walk");
		assertTrue(from.endsWith("\npart\n"));
		Library mine = library;
		library = new Library(temp.newFolder(), temp.newFolder());
		unpack(read(all));
		assertTrue(find(read(part)).same());
		Map<String, String> change = Map.of("Walk/main.frag",
				change("one", "9.0"));
		Map<String, State> stays = Map.of("main.frag", State.CHANGES,
				"extra.txt", State.KEPT);
		assertEquals(stays, find(answer("Walk", change)).update().files());

		library = new Library(temp.newFolder(), temp.newFolder());
		unpack(read(part));
		write("Walk/main.frag", change("one", "9.0"));
		share("Walk");
		assertTrue(from.endsWith("\npart\n"));
		library = mine;
		assertEquals(stays, find(answer("Walk", change)).update().files());

		from = says(all);
		assertEquals(State.GOES, find(answer("Walk", change)).update()
				.files().get("extra.txt"));
	}

	// Both answer with the app, so neither says that it knows of the other.
	@Test
	public void theAnswersOfTwoFriendsComeTogether() throws Exception {
		File zip = share("Walk");
		Library mine = library;
		List<Unzip> answers = new ArrayList<>();
		for (String name : new String[]{"one", "five"}) {
			library = new Library(temp.newFolder(), temp.newFolder());
			unpack(read(zip));
			write("Walk/main.frag", change(name, "9.0"));
			answers.add(read(pack("Walk", "Walk")));
		}
		library = mine;
		for (Unzip answer : answers) {
			update(answer, find(answer));
		}
		assertEquals(change("one", "9.0").replace("5.0", "9.0"),
				text("Walk/main.frag"));
	}

	// The one shared first is taken again, and then that of the answer.
	@Test
	public void anEarlierTextIsOlderHoweverOftenItIsTaken() throws Exception {
		File zip = share("Walk");
		Unzip answer = answer("Walk", Map.of("Walk/main.frag",
				change("one", "9.0")));
		update(answer, find(answer));
		for (int i = 0; i < 2; ++i) {
			// Each is read anew, as by a tap.
			ZipFound found = find(read(zip));
			assertTrue(found.older());
			assertEquals(State.CHANGES, found.update().files().get(
					"main.frag"));
			update(read(zip), found);
			assertEquals(MAIN, text("Walk/main.frag"));
			answer = answer("Walk", Map.of("Walk/main.frag",
					change("one", "9.0")));
			found = find(answer);
			assertTrue(found.older());
			update(answer, found);
			assertEquals(change("one", "9.0"), text("Walk/main.frag"));
		}
	}

	// A friend's ZIP is taken and the folder passed on, then Undo takes all of
	// it back: the same ZIP and the friend's next are new again.
	@Test
	public void afterUndoOfOneThatWasPassedOnItIsNotUpToDate()
			throws Exception {
		for (boolean app : new boolean[]{false, true}) {
			setUpWalk();
			File zip = share("Walk");
			Library mine = library;
			library = new Library(temp.newFolder(), temp.newFolder());
			unpack(read(zip));
			write("Walk/main.frag", change("one", "9.0"));
			File theirs = pack("Walk", "Walk");
			String made = from;
			library = mine;
			from = says(zip);
			Unzip answer = app ? read(theirs) : answer("Walk", Map.of(
					"Walk/main.frag", change("one", "9.0")));
			String says = app ? made : from;
			ZipWriting writing = update(answer, find(answer));
			share("Walk");
			assertNull(writing.undo(library.files(), library.store()));
			assertEquals(MAIN, text("Walk/main.frag"));
			for (String to : new String[]{"9.0", "8.0"}) {
				from = says;
				ZipFound found = find(answer("Walk", Map.of("Walk/main.frag",
						change("one", to))));
				assertFalse(found.same());
				assertFalse(found.older());
				assertEquals(Map.of("main.frag", State.CHANGES),
						found.update().files());
			}
		}
	}

	// Shared on with a file of the user's it is no longer as it came: the ZIP
	// they shared is not what is here after Undo either.
	@Test
	public void afterUndoWhatWasSharedOnWithMoreIsNotUpToDate()
			throws Exception {
		share("Walk");
		Unzip answer = answer("Walk", Map.of("Walk/main.frag",
				change("one", "9.0")));
		ZipWriting writing = update(answer, find(answer));
		File zip = pack(sharing("Walk/main.frag"), "Walk",
				List.of("Walk/notes.txt"));
		keep(zip);
		assertTrue(find(read(zip)).same());
		assertNull(writing.undo(library.files(), library.store()));
		ZipFound found = find(read(zip));
		assertFalse(found.same());
		assertEquals(State.CHANGES, found.update().files().get("main.frag"));
		update(read(zip), found);
		assertEquals(change("one", "9.0"), text("Walk/main.frag"));
		assertEquals("mine alone\n", text("Walk/notes.txt"));
	}

	// A friend has the whole first ZIP and then one without a file that came
	// later, the user's or another friend's: theirs says that it lacks some.
	@Test
	public void aFileNotTickedLaterStaysWhereTheFirstWasWhole()
			throws Exception {
		for (boolean own : new boolean[]{true, false}) {
			setUpWalk();
			File first = share("Walk");
			assertFalse(from.contains("part"));
			Library mine = library;
			Library friend = library = new Library(temp.newFolder(),
					temp.newFolder());
			unpack(read(first));
			library = mine;
			if (own) {
				write("Walk/more.txt", "my words\n");
				first = pack(sharing("Walk/main.frag"), "Walk",
						List.of("Walk/more.txt"));
				keep(first);
			}
			library = new Library(temp.newFolder(), temp.newFolder());
			unpack(read(first));
			write("Walk/more.txt", "my words\n");
			write("Walk/main.frag", change("one", "2.0"));
			Unzip answer = read(pack(sharing("Walk/main.frag"), "Walk",
					List.of("Walk/more.txt")));
			library = mine;
			update(answer, find(answer));
			File part = share("Walk");
			assertTrue(from.endsWith("\npart\n"));

			library = friend;
			update(read(part), find(read(part)));
			write("Walk/main.frag", change("one", "3.0"));
			File theirs = share("Walk");
			assertTrue(from.endsWith("\npart\n"));
			library = mine;
			ZipFound found = find(read(theirs));
			assertEquals(Map.of("main.frag", State.CHANGES, "more.txt",
					State.KEPT), found.update().files());
			update(read(theirs), found);
			assertEquals("my words\n", text("Walk/more.txt"));
		}
	}

	// The app ended before it was kept what was shared, or it went with a
	// state, which is never kept. It came back in one ZIP; another is made
	// from the first and does not know of it.
	@Test
	public void wordsThatWentOutWithoutARecordStay() throws Exception {
		for (boolean state : new boolean[]{false, true}) {
			setUpWalk();
			File first = share("Walk");
			write("Walk/main.frag", change("one", "9.0"));
			pack("Walk", "Walk");
			if (state) {
				from = null;
			}
			String both = change("one", "9.0").replace("5.0", "8.0");
			Unzip answer = answer("Walk", Map.of("Walk/main.frag", both));
			if (state) {
				// As the user decides for the ZIP's, which has their word.
				write("Walk/main.frag", both);
				assertTrue(answer.record().in(path("Walk")).keepBeside(
						library.store().folder(), false));
			} else {
				update(answer, find(answer));
			}
			assertEquals(both, text("Walk/main.frag"));
			from = says(first);
			Unzip other = answer("Walk", Map.of("Walk/main.frag",
					change("three", "7.0")));
			ZipFound found = find(other);
			assertEquals(State.MERGED, found.update().files().get(
					"main.frag"));
			update(other, found);
			assertEquals(both.replace("3.0", "7.0"), text("Walk/main.frag"));
		}
	}

	// The record of the one that left files out goes, as more came since; what
	// its owner may not know stays said.
	@Test
	public void filesLeftOutOnceAreToldHoweverManyComeSince()
			throws Exception {
		setUpWalk();
		share("Walk");
		String first = from;
		for (int i = 0; i < 3; ++i) {
			from = first + (i == 0 ? "part\n" : "");
			Unzip answer = answer("Walk", Map.of("Walk/main.frag",
					change("one", i + ".0")));
			update(answer, find(answer)).discard();
		}
		for (int i = 0; i < 7; ++i) {
			write("Walk/main.frag", change("two", i + ".0"));
			share("Walk");
			assertTrue("" + i, from.endsWith("\npart\n"));
		}
	}

	// Passed on without a file once, then without it as it was deleted.
	@Test
	public void whoLeftAFileOutOnceCanDeleteItLater() throws Exception {
		File zip = pack(sharing("Walk/main.frag"), "Walk",
				List.of("Walk/notes.txt"));
		library = new Library(temp.newFolder(), temp.newFolder());
		unpack(read(zip));
		share("Walk");
		assertTrue(from.endsWith("\npart\n"));
		assertTrue(new File(library.folder(), "Walk/notes.txt").delete());
		share("Walk");
		assertFalse(from.contains("part"));
	}

	// The clock was ahead when it was shared, and is right at the update.
	@Test
	public void undoTakesNothingOfBeforeTheUpdate() throws Exception {
		setUpWalk();
		File zip = pack("Walk", "Walk");
		ZipRecord ahead = read(zip).record();
		assertTrue(new ZipRecord(path("Walk"), ahead.zip(), ahead.newest(),
				ahead.unpacked() + 3_600_000, ahead.files(), ahead.texts(),
				ahead.ids()).keepBeside(library.store().folder(), true));
		Map<String, String> before = all();
		Unzip answer = answer("Walk", Map.of("Walk/main.frag",
				change("one", "9.0")));
		ZipWriting writing = update(answer, find(answer));
		assertNull(writing.undo(library.files(), library.store()));
		assertEquals(before, all());
	}

	// A library of its own, with a shader of two files.
	private void setUpWalk() throws IOException {
		library = new Library(temp.newFolder(), temp.newFolder());
		write("Walk/main.frag", MAIN);
		write("Walk/sea.glsl", SEA);
	}

	private static String change(String name, String to) {
		return MAIN.replaceFirst("(float " + name + " = )[0-9.]+", "$1" + to);
	}

	// The author's, with a file the shader does not read.
	private void unpackTide() throws IOException {
		Unzip zip = zip("Tide.zip", FIRST, Map.of("Tide/main.frag", MAIN,
				"Tide/sea.glsl", SEA, "Tide/extra.glsl", "e\n"));
		assertEquals(path("Tide"), unpack(zip));
	}

	private ProjectPath unpack(Unzip zip) {
		zip.recordIn(library.store());
		Unzip.Writing writing = zip.into(library.files(), null, List.of(),
				() -> null, null, new Unzip.Unfinished(new File(
						temp.getRoot(), "notes"), "key"));
		Unzip.Result result = null;
		while (result == null && !writing.isFailed()) {
			result = writing.step();
		}
		assertNotNull(result);
		return result.folder();
	}

	private File share(String folder) throws IOException {
		return share(folder, folder);
	}

	private File share(String folder, String name) throws IOException {
		File zip = pack(folder, name);
		keep(zip);
		return zip;
	}

	private File pack(String folder, String name) throws IOException {
		return pack(sharing(folder + "/main.frag"), name);
	}

	private Sharing sharing(String file) throws IOException {
		return Sharing.of(library.files(), null, path(file), BuiltinNames.ALL);
	}

	private File pack(Sharing sharing, String name) throws IOException {
		return pack(sharing, name, List.of());
	}

	private File pack(Sharing sharing, String name, List<String> more)
			throws IOException {
		File zip = sharing.write(library.files(), more, OwnNumbers.NONE,
				() -> true, shared, name, null, library, 1f, "1",
				FIRST + 2000L * ++shares);
		from = says(zip);
		return zip;
	}

	private void keep(File zip) throws IOException {
		File staging = temp.newFolder();
		Unzip read = new Unzip(staging);
		read.readShared(zip);
		read.keepShared(library);
		assertFalse(staging.exists());
	}

	// The line a friend's computer leaves as it is.
	private String says(File zip) throws IOException {
		try (ZipFile file = new ZipFile(zip)) {
			for (ZipEntry entry : Collections.list(file.entries())) {
				if (entry.getName().endsWith("/" + ZipOrigin.FILE)) {
					return new String(file.getInputStream(entry)
							.readAllBytes(), StandardCharsets.UTF_8);
				}
			}
		}
		return null;
	}

	// The shader's two files, or what there is in their place.
	private Unzip answer(String folder, Map<String, String> changed)
			throws IOException {
		Map<String, String> files = new TreeMap<>(Map.of(
				folder + "/main.frag", MAIN, folder + "/sea.glsl", SEA));
		if (from != null) {
			files.put(folder + "/" + ZipOrigin.FILE, from);
		}
		files.putAll(changed);
		return zip(folder + " (1).zip", FIRST + 60_000, files);
	}

	private Unzip zip(String name, long time, Map<String, String> files)
			throws IOException {
		List<String> contents = new ArrayList<>();
		for (Map.Entry<String, String> file : new TreeMap<>(files)
				.entrySet()) {
			contents.add(file.getKey());
			contents.add(file.getValue());
		}
		Unzip unzip = new Unzip(temp.newFolder());
		assertNull(unzip.read(new ByteArrayInputStream(ZipRecordTest.zip(time,
				contents.toArray(new String[0]))), name, "Untitled"));
		return unzip;
	}

	private Unzip read(File zip) throws IOException {
		Unzip unzip = new Unzip(temp.newFolder());
		assertNull(unzip.read(new ByteArrayInputStream(Files.readAllBytes(
				zip.toPath())), zip.getName(), "Untitled"));
		return unzip;
	}

	private ZipFound find(Unzip zip) throws IOException {
		return ZipFound.of("key", library.store(), library.files(),
				zip.record(), BuiltinNames.ALL);
	}

	private File updating() {
		return new File(temp.getRoot(), "updating");
	}

	private ZipWriting ready(Unzip zip, ZipFound found) throws Exception {
		return ZipWriting.of(updating(), "key", library.store(),
				library.files(), found.update(), found.came(), zip, 1L << 40);
	}

	private ZipWriting update(Unzip zip, ZipFound found) throws Exception {
		ZipWriting writing = ready(zip, found);
		assertNull(writing.write(library.files(), library.store()));
		return writing;
	}

	private ZipWriting.Stores stores() {
		return new ZipWriting.Stores() {
			@Override
			public ProjectStore files(String key) {
				return library.files();
			}

			@Override
			public PictureStore store(String key) {
				return library.store();
			}
		};
	}

	private void rename(String from, String to) {
		assertTrue(new File(library.folder(), from).renameTo(new File(
				library.folder(), to)));
		library.store().kept().follow(new Journal.Move(path(from), path(to)));
	}

	private int records() {
		String[] records = new File(library.store().folder(), "unzipped")
				.list((in, name) -> !name.endsWith(".tmp"));
		return records != null ? records.length : 0;
	}

	private void write(String name, String text) throws IOException {
		File file = new File(library.folder(), name);
		assertTrue(file.getParentFile().isDirectory() ||
				file.getParentFile().mkdirs());
		Files.writeString(file.toPath(), text);
	}

	private String text(String name) throws IOException {
		return Files.readString(new File(library.folder(), name).toPath());
	}

	private Map<String, String> all() throws IOException {
		Map<String, String> all = new TreeMap<>();
		for (File folder : new File[]{library.folder(),
				new File(library.store().folder(), "unzipped")}) {
			try (var paths = Files.walk(folder.toPath())) {
				for (var file : (Iterable<java.nio.file.Path>) paths
						.filter(Files::isRegularFile)
						.filter(one -> !one.toString().endsWith(".tmp"))
						::iterator) {
					all.put(file.toString(), new String(Files.readAllBytes(
							file), StandardCharsets.ISO_8859_1));
				}
			}
		}
		return all;
	}

	private static ProjectPath path(String path) {
		return ProjectPath.of(path);
	}
}
