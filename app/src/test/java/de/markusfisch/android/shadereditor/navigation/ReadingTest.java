package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ReadingTest {
	private static final Level ROOT = Level.root("abcd1234");

	@Test
	public void aFolderLevelKnowsItsFolderAndComesBackFromItsName() {
		Level inner = ROOT.enter("lib").enter("noise");
		assertEquals("abcd1234", inner.key());
		assertEquals("lib/noise", inner.path());
		assertNull(ROOT.path());
		assertNull(Level.TOP.key());
		assertEquals(inner, Level.of(inner.name()));
		assertEquals(Level.TOP, Level.of(Level.TOP.name()));
		// The examples are a folder like any other: no level of their own.
		assertNull(Level.of("examples"));
		assertEquals(Level.TOP, inner.up().up().up());
	}

	@Test
	public void aFolderLeadsIntoItsLevelAndAFileIsKnownByItsPath() {
		List<Row> rows = listed(new Reading.Entry("lib", true),
				new Reading.Entry("main.frag", false),
				new Reading.Entry("Paper.PNG", false))
				.rows(ROOT.enter("sub"), "Show more", "%1$d of %2$d",
						null, Set.of());
		assertEquals(ROOT.enter("sub").enter("lib"), rows.get(0).enters());
		assertEquals(Tap.ENTER, Tap.of(rows.get(0).kind(), false));
		assertEquals("sub/main.frag", rows.get(1).key());
		assertEquals(Row.Kind.TEXT, rows.get(1).kind());
		assertEquals(Row.Kind.IMAGE, rows.get(2).kind());
	}

	@Test
	public void namesThatStartWithADotAreLeftOut() {
		List<Row> rows = listed(new Reading.Entry(".git", true),
				new Reading.Entry("main.frag", false))
				.rows(ROOT, "Show more", "%1$d of %2$d",
						null, Set.of());
		assertEquals(1, rows.size());
		assertEquals("main.frag", rows.get(0).name());
	}

	@Test
	public void rowsComeInPagesWithARowForTheRest() {
		List<Reading.Entry> entries = new ArrayList<>();
		for (int i = 0; i < 300; ++i) {
			entries.add(new Reading.Entry("f" + i + ".glsl", false));
		}
		Reading reading = Reading.started().listed(entries);
		List<Row> rows = reading.rows(ROOT, "Show more", "%1$d of %2$d",
						null, Set.of());
		assertEquals(201, rows.size());
		Row more = rows.get(200);
		assertEquals(Tap.MORE, Tap.of(more.kind(), false));
		assertEquals("200 of 300", more.detail());
		assertEquals(300, reading.more().rows(ROOT, "Show more", "%1$d of %2$d",
						null, Set.of()).size());
	}

	// The main shader first, then folders and shaders, then the rest.
	@Test
	public void theMainShaderIsFirstAndFilesAreLast() {
		assertEquals(List.of("main.frag", "a.frag", "z", "b.glsl"),
				names(listed(new Reading.Entry("a.frag", false),
						new Reading.Entry("b.glsl", false),
						new Reading.Entry("main.frag", false),
						new Reading.Entry("z", true))
						.rows(ROOT, "Show more", "%1$d of %2$d",
								"main.frag", Set.of())));
	}

	// Sorted by what is read, and still the folder it is.
	@Test
	public void aFolderCalledSomethingElseStandsWhereThatNameSorts() {
		Level in = Level.folder("k", "Mine");
		List<Row> rows = Reading.started().listed(List.of(
				new Reading.Entry("Animals", true),
				new Reading.Entry("Birds", true),
				new Reading.Entry("Cats", true)))
				.called("Mine", Map.of("Mine/Animals", "Tiere", "Birds", "x"))
				.rows(in, "more", "%d %d", null, Set.of());
		assertEquals(List.of("Birds", "Cats", "Tiere"), names(rows));
		assertEquals("Mine/Animals", rows.get(2).key());
		assertEquals("Mine/Animals", rows.get(2).enters().path());
	}

	private static List<String> names(List<Row> rows) {
		List<String> names = new ArrayList<>();
		for (Row row : rows) {
			names.add(row.name());
		}
		return names;
	}

	// Read again after a rename, the folder keeps its rows and pages
	// shown until the new ones come, so the list stays where it was.
	@Test
	public void readAgainKeepsWhatIsShown() {
		List<Reading.Entry> entries = new ArrayList<>();
		for (int i = 0; i < 250; ++i) {
			entries.add(new Reading.Entry(String.format("f%03d.frag", i),
					false, i));
		}
		Reading read = Reading.started().listed(entries).more();
		Reading again = read.again();
		assertEquals(250, again.rows(ROOT, "Show more", "%1$d of %2$d",
						null, Set.of()).size());
		// No line comes under rows that are there.
		assertNull(again.notice());
		List<Reading.Entry> renamed = new ArrayList<>(entries);
		renamed.remove(0);
		renamed.add(new Reading.Entry("renamed.frag", false, 0));
		Reading relisted = again.listed(renamed);
		assertNull(relisted.notice());
		assertEquals(250, relisted.rows(ROOT, "Show more", "%1$d of %2$d",
						null, Set.of()).size());
		assertEquals("renamed.frag", relisted.rows(ROOT, "Show more", "%1$d of %2$d",
						null, Set.of()).get(249).name());
		// A read that fails says so, as a first read does.
		assertEquals(Notice.Kind.FAILED, read.again().failed("gone")
				.notice().kind());
	}

	@Test
	public void stopIsOfferedFromTheStartOfARead() {
		assertEquals(List.of(Notice.Action.STOP),
				Reading.started().notice().actions());
	}

	@Test
	public void aResultAfterStoppingChangesNothing() {
		Reading stopped = Reading.started().stopped();
		assertEquals(stopped, stopped.listed(List.of(
				new Reading.Entry("main.frag", false))));
		assertEquals(List.of(Notice.Action.TRY_AGAIN),
				stopped.notice().actions());
	}

	// What it delivers late is dropped whole: it lists nothing again.
	@Test
	public void aStoppedReadIsNotAwaited() {
		Reading reading = Reading.started();
		assertTrue(reading.awaits(reading.generation()));
		assertFalse(reading.stopped().awaits(reading.generation()));
	}

	// Stopped and tried again while the first read still runs: that
	// one's end is not taken for the new read's.
	@Test
	public void tryingAgainAwaitsOnlyTheNewRead() {
		Reading stopped = Reading.started().stopped();
		Reading again = stopped.again();
		assertFalse(again.awaits(stopped.generation()));
		assertTrue(again.awaits(again.generation()));
	}

	@Test
	public void aFailureSaysWhyAndOffersToTryAgain() {
		Notice notice = Reading.started().failed("I/O error").notice();
		assertEquals(Notice.Kind.FAILED, notice.kind());
		assertEquals("I/O error", notice.reason());
		assertEquals(List.of(Notice.Action.TRY_AGAIN), notice.actions());
	}

	@Test
	public void aRevokedGrantOrGoneStorageAsksToChooseAgain() {
		Notice revoked = Reading.started().failed("lost access", true,
				false, false).notice();
		assertEquals(Notice.Kind.LOST_FOLDER, revoked.kind());
		assertEquals(List.of(Notice.Action.CHOOSE_AGAIN,
				Notice.Action.REMOVE), revoked.actions());
		assertEquals(Notice.Kind.LOST_FOLDER, Reading.started().failed(
				"gone", false, true, false).notice().kind());
		assertEquals(Notice.Kind.LOST_FILE, Reading.started().failed(
				"gone", false, true, true).notice().kind());
	}

	@Test
	public void aFailureWithTheGrantHeldOffersToTryAgain() {
		Reading failed = Reading.started().failed("I/O error", true, true,
				false);
		assertFalse(failed.isLost());
		assertEquals(Notice.Kind.FAILED, failed.notice().kind());
	}

	@Test
	public void anEmptyFolderSaysSoAndAFullOneSaysNothing() {
		assertEquals(Notice.Kind.EMPTY, listed(
				new Reading.Entry(".hidden", false)).notice().kind());
		assertNull(listed(new Reading.Entry("a.glsl", false)).notice());
	}

	@Test
	public void theIconOfAFileIsAHintFromItsName() {
		List<Row> rows = listed(new Reading.Entry("photo.JPG", false),
				new Reading.Entry("main.frag", false),
				new Reading.Entry("notes", false),
				new Reading.Entry("lib.glsl", false))
				.rows(ROOT, "Show more", "%1$d of %2$d",
						null, Set.of());

		// By name alone: a shader named photo.JPG would show as a
		// picture here and still open as text.
		java.util.Map<String, Row.Kind> kinds = new java.util.HashMap<>();
		for (Row row : rows) {
			kinds.put(row.name(), row.kind());
		}
		assertEquals(Row.Kind.IMAGE, kinds.get("photo.JPG"));
		assertEquals(Row.Kind.TEXT, kinds.get("main.frag"));
		assertEquals(Row.Kind.TEXT, kinds.get("notes"));
		assertEquals(Row.Kind.TEXT, kinds.get("lib.glsl"));
	}

	// A file larger than the editor opens, by the size its listing
	// told, cannot be opened here: a tap says why.
	@Test
	public void aFileTooLargeCannotBeOpened() {
		List<Row> rows = listed(
				new Reading.Entry("data.bin", false, 0, Face.LARGEST + 1),
				new Reading.Entry("huge.png", false, 0, Face.LARGEST + 1),
				new Reading.Entry("main.frag", false, 0, Face.LARGEST))
				.rows(ROOT, "Show more", "%1$d of %2$d",
						null, Set.of());
		assertEquals(Row.Kind.OTHER, rows.get(1).kind());
		assertEquals(Row.Kind.OTHER, rows.get(2).kind());
		assertEquals(Row.Kind.TEXT, rows.get(0).kind());
		assertEquals(Tap.SAY_WHY, Tap.of(rows.get(1).kind(), false));
		assertTrue(rows.get(1).picture().dim());
	}

	private static Reading listed(Reading.Entry... entries) {
		return Reading.started().listed(List.of(entries));
	}

	// Two reads overlap, as after two renames close together: the one
	// asked for last wins, whichever ends first (from a review's probe,
	// with the generation each read now carries).
	@Test
	public void oldestCompletionCannotConsumeTheNewReread() {
		List<Reading.Entry> old = List.of(new Reading.Entry("a.frag", false));
		List<Reading.Entry> fresh = List.of(
				new Reading.Entry("b.frag", false));
		Reading a = Reading.started().again();
		// B is asked for while A still reads.
		Reading b = a.again();
		Reading afterA = b.listed(old, a.generation());
		Reading afterB = afterA.listed(fresh, b.generation());
		assertEquals(fresh, afterB.entries());
		// The other way round: B ends first, then A, which is dropped.
		Reading bFirst = b.listed(fresh, b.generation());
		assertEquals(fresh, bFirst.listed(old, a.generation()).entries());
		// A failure of the older read is dropped too.
		assertEquals(Reading.Phase.READING, b.failed("gone", true, true,
				false, a.generation()).phase());
	}
}
