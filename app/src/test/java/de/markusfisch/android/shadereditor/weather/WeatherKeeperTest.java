package de.markusfisch.android.shadereditor.weather;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;

import de.markusfisch.android.shadereditor.project.Said;

public class WeatherKeeperTest {
	private static final long MINUTE = 60000L;
	private static final long HOUR = 60 * MINUTE;
	private static final Town TOKYO = new Town("Tokyo", "Japan",
			35.6895, 139.6917);
	private static final Town SUVA = new Town("Suva", "Fiji", -18.14, 178.44);

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	// What waits for the keeper's thread.
	private final Queue<Runnable> work = new ArrayDeque<>();
	private final List<Town> asked = new ArrayList<>();
	private File file;
	private WeatherKeeper keeper;
	// At the beginning of a step.
	private long now = 1_798_752_600_000L;
	// Null where there is no net.
	private String answer = new Answers(97).all("temperature_2m", "3")
			.toString();
	private int told;
	// Where the phone is, or null where nobody says it.
	private Town here = Town.phone(52.52, 13.41);
	private int sought;
	// Runs while the service is asked.
	private Runnable meanwhile = () -> {
	};

	// Runs while the phone is looked for.
	private Runnable searching = () -> {
	};

	@Before
	public void open() throws IOException {
		file = new File(folder.getRoot(), "weather");
		keeper = keeper();
		keeper.watch(() -> ++told);
	}

	private WeatherKeeper keeper() {
		var made = new WeatherKeeper(file, new WeatherKeeper.Service() {
			@Override
			public String forecast(Town town) throws IOException {
				asked.add(town);
				meanwhile.run();
				if (answer == null) {
					throw new IOException("no net");
				}
				return answer;
			}

			@Override
			public List<Town> towns(String name, String language) {
				return List.of();
			}
		}, () -> {
			++sought;
			searching.run();
			return here;
		}, work::add, () -> now);
		run();
		return made;
	}

	private void run() {
		while (!work.isEmpty()) {
			work.remove().run();
		}
	}

	// As a picture does that is drawn now.
	private void draw() {
		keeper.wanted(now, true);
		run();
	}

	private Float temperature() {
		var at = keeper.at(now);
		return at != null ? at.temperature() : null;
	}

	@Test
	public void nothingIsAskedBeforeAPlaceIsSet() {
		draw();
		assertEquals(List.of(), asked);
		assertNull(keeper.place());
		assertNull(temperature());
		assertFalse(file.exists());
	}

	@Test
	public void onlyWhatIsRoundedIsKnownOfAPlace() {
		keeper.setTown(TOKYO);
		draw();
		assertEquals(35.7, asked.get(0).latitude(), 0);
		assertEquals(139.7, asked.get(0).longitude(), 0);
		assertEquals(35.7f, keeper.place().latitude(), 0f);
		assertEquals("0.0", "" + new Town("", "", -.04, 0).latitude());
		assertEquals(180.0, new Town("", "", 0, 179.97).longitude(), 0);
		assertEquals(-180.0, new Town("", "", 0, -179.97).longitude(), 0);
	}

	// Two pictures at once, the app's and the wallpaper's, ask once, and
	// then once an hour.
	@Test
	public void howeverManyReadItOneAsksOnceAnHour() {
		keeper.setTown(TOKYO);
		keeper.wanted(now, true);
		keeper.wanted(now, true);
		run();
		assertEquals(1, asked.size());
		assertEquals(3f, temperature(), 0f);
		for (int i = 1; i < 60; ++i) {
			now += MINUTE;
			draw();
		}
		assertEquals(1, asked.size());
		assertEquals(59 * 60f, keeper.at(now).age(), 0f);
		now += MINUTE;
		draw();
		assertEquals(2, asked.size());
		assertEquals(0f, keeper.at(now).age(), 0f);
	}

	@Test
	public void aDayWithoutANetHasWeatherAndTheNextHasNone() {
		keeper.setTown(TOKYO);
		draw();
		answer = null;
		now += 24 * HOUR - 1;
		draw();
		assertEquals(3f, temperature(), 0f);
		assertTrue(keeper.at(now).age() < 86400f);
		now += 1;
		assertNull(temperature());
		assertNotNull("the place stays", keeper.place());
	}

	// 429 is one, too: whoever does not answer is left alone for a while.
	@Test
	public void afterAFailureItAsksAgainInAQuarterOfAnHour() {
		keeper.setTown(TOKYO);
		answer = null;
		draw();
		now += 15 * MINUTE - 1;
		draw();
		assertEquals(1, asked.size());
		now += 1;
		answer = "<html>";
		draw();
		assertEquals(2, asked.size());
		assertNull(temperature());
	}

	@Test
	public void aBrokenAnswerLeavesTheLastOne() {
		keeper.setTown(TOKYO);
		draw();
		answer = "{\"error\":true}";
		now += HOUR;
		draw();
		assertEquals(2, asked.size());
		assertEquals(3600f, keeper.at(now).age(), 0f);
		keeper = keeper();
		assertEquals(3f, temperature(), 0f);
	}

	@Test
	public void aClockThatWasSetBackAsksAgain() {
		keeper.setTown(TOKYO);
		draw();
		now -= 10 * MINUTE;
		draw();
		assertEquals(1, asked.size());
		assertEquals(0f, keeper.at(now).age(), 0f);
		now -= 48 * HOUR;
		assertNull(temperature());
		draw();
		assertEquals(2, asked.size());
		assertEquals(3f, temperature(), 0f);
	}

	// The steps begin with the quarter of an hour the answer came in.
	@Test
	public void anAnswerIsReadFromTheStepItCameIn() {
		answer = new Answers(97).with("temperature_2m",
				"0,15,30" + ",30".repeat(94)).toString();
		now += 5 * MINUTE;
		keeper.setTown(TOKYO);
		draw();
		assertEquals(5f, temperature(), 1e-4f);
		now += 15 * MINUTE;
		assertEquals(20f, temperature(), 1e-4f);
	}

	@Test
	public void theLastAnswerIsThereWhenTheAppStartsAgain() {
		keeper.setTown(TOKYO);
		draw();
		now += 30 * MINUTE;
		keeper = keeper();
		assertEquals(TOKYO, keeper.town());
		assertEquals(1800f, keeper.at(now).age(), 0f);
		draw();
		assertEquals(1, asked.size());
	}

	@Test
	public void aPlaceWithoutAnAnswerYetIsKeptToo() {
		keeper.setTown(TOKYO);
		run();
		keeper = keeper();
		assertEquals(TOKYO, keeper.town());
		assertNull(temperature());
	}

	@Test
	public void turnedOffNothingOfItStays() {
		keeper.setTown(TOKYO);
		draw();
		told = 0;
		keeper.setTown(null);
		run();
		assertEquals(1, told);
		assertNull(keeper.place());
		assertNull(temperature());
		assertEquals(0, folder.getRoot().list().length);
	}

	// The answer for the place before is not taken for this one's.
	@Test
	public void anotherPlaceSetWhileItAsksIsAskedForNext() {
		keeper.watch(() -> keeper.wanted(now, true));
		meanwhile = () -> {
			meanwhile = () -> {
			};
			keeper.setTown(SUVA);
		};
		keeper.setTown(TOKYO);
		run();
		assertEquals(List.of(TOKYO, SUVA), asked);
		assertEquals(SUVA, keeper.town());
		assertEquals(3f, temperature(), 0f);
		assertEquals(SUVA, keeper().town());
	}

	@Test
	public void turnedOffWhileItAsksNothingIsWritten() {
		keeper.setTown(TOKYO);
		meanwhile = () -> keeper.setTown(null);
		draw();
		assertEquals(List.of(TOKYO), asked);
		assertNull(temperature());
		assertFalse(file.exists());
	}

	@Test
	public void turnedOffBeforeItIsSentNothingIsSent() {
		keeper.setTown(TOKYO);
		run();
		keeper.wanted(now, true);
		keeper.setTown(null);
		run();
		assertEquals(List.of(), asked);
	}

	// And at once, not a quarter of an hour later.
	@Test
	public void movedBeforeItIsSentOnlyTheNewPlaceIsSent() {
		keeper.watch(() -> keeper.wanted(now, true));
		keeper.setTown(TOKYO);
		keeper.setTown(SUVA);
		run();
		assertEquals(List.of(SUVA), asked);
		assertEquals(3f, temperature(), 0f);
	}

	@Test
	public void anAnswerThatIsNoWholeDayIsAskedForAgain() {
		keeper.setTown(TOKYO);
		draw();
		answer = new Answers(1).toString();
		now += HOUR;
		draw();
		assertEquals("the last one goes on", 3f, temperature(), 0f);
		now += 15 * MINUTE;
		draw();
		assertEquals(3, asked.size());
	}

	private Said.Kind lack() {
		var lack = keeper.lack(now);
		return lack != null ? lack.kind() : null;
	}

	@Test
	public void whatIsMissingIsSaidOnceItIsKnown() {
		assertEquals(Said.Kind.WEATHER_NO_PLACE, lack());
		answer = null;
		keeper.setTown(TOKYO);
		assertNull("it was not asked yet", lack());
		draw();
		assertEquals(Said.Kind.WEATHER_NO_ANSWER, lack());

		answer = new Answers(97).toString();
		int before = told;
		keeper.tryAgain();
		assertTrue(told > before);
		assertNull(lack());
		draw();
		assertNull(lack());
		assertEquals(2, asked.size());

		answer = null;
		now += 2 * HOUR;
		draw();
		assertNull("yesterday's goes on", lack());
		now += 22 * HOUR;
		assertEquals(Said.Kind.WEATHER_OLD, lack());
		keeper.setTown(null);
		assertEquals(Said.Kind.WEATHER_NO_PLACE, lack());
	}

	// Else a place that is set would be said to be missing at each start.
	@Test
	public void beforeTheFileIsReadNothingIsMissing() {
		var early = new WeatherKeeper(file, null, null, work::add, () -> now);
		assertNull(early.lack(now));
		run();
		assertEquals(Said.Kind.WEATHER_NO_PLACE, early.lack(now).kind());
	}

	@Test
	public void aFileThatIsNotWholeIsNone() throws IOException {
		try (var out = new java.io.FileWriter(file)) {
			out.write("Tokyo\nJapan\n35.7");
		}
		assertNull(keeper().town());
	}

	// What the settings do once another server is kept.
	@Test
	public void anotherServerIsAskedAtOnceThoughTheAnswerIsNew() {
		keeper.setTown(TOKYO);
		draw();
		assertEquals(1, asked.size());
		keeper.tryAgain();
		draw();
		assertEquals(2, asked.size());
	}

	@Test
	public void thePhonesPlaceIsFoundRoundedAndFollowed() {
		keeper.setTown(Town.PHONE);
		run();
		assertEquals("not before a picture reads it", 0, sought);
		assertNull(keeper.place());
		assertNull(lack());
		draw();
		assertEquals(List.of(Town.phone(52.5, 13.4)), asked);
		assertEquals(52.5f, keeper.place().latitude(), 0f);
		assertEquals(3f, temperature(), 0f);
		assertTrue(keeper().town().isPhone());
		assertEquals(52.5f, keeper().place().latitude(), 0f);

		here = Town.phone(-18.14, 178.44);
		now += HOUR - 1;
		draw();
		assertEquals(1, sought);
		now += 1;
		draw();
		assertEquals(Town.phone(-18.1, 178.4), asked.get(1));
		assertEquals(178.4f, keeper.place().longitude(), 0f);
	}

	// As in flight mode, or where somebody took the permission back.
	@Test
	public void notFoundTheLastWeatherGoesOnAndThenItIsSaid() {
		keeper.setTown(Town.PHONE);
		draw();
		here = null;
		now += HOUR;
		draw();
		assertEquals("nobody is asked for it", 1, asked.size());
		assertEquals(3f, temperature(), 0f);
		assertEquals(52.5f, keeper.place().latitude(), 0f);
		assertNull(lack());
		now += 23 * HOUR;
		assertEquals(Said.Kind.WEATHER_NO_PHONE, lack());

		here = Town.phone(52.52, 13.41);
		draw();
		assertNull(lack());
		assertEquals(2, asked.size());
	}

	@Test
	public void neverFoundItIsSaidAndLookedForAgain() {
		here = null;
		keeper.watch(() -> keeper.wanted(now, true));
		keeper.setTown(Town.PHONE);
		run();
		assertEquals(Said.Kind.WEATHER_NO_PHONE, lack());
		assertNull(keeper.place());
		assertEquals(1, sought);
		now += 15 * MINUTE;
		draw();
		assertEquals(2, sought);
		assertEquals(List.of(), asked);
		keeper.setTown(TOKYO);
		run();
		assertNull(lack());
		assertEquals(List.of(TOKYO), asked);
		assertEquals(2, sought);
	}

	@Test
	public void aPictureOfThePlaceAloneFindsThePhoneAndAsksNoServer() {
		keeper.setTown(Town.PHONE);
		keeper.wanted(now, false);
		run();
		assertEquals(52.5f, keeper.place().latitude(), 0f);
		keeper.wanted(now + HOUR - 1, false);
		run();
		assertEquals(1, sought);
		now += HOUR;
		here = Town.phone(-18.14, 178.44);
		keeper.wanted(now, false);
		run();
		assertEquals(-18.1f, keeper.place().latitude(), 0f);
		assertEquals(List.of(), asked);
		keeper.setTown(TOKYO);
		keeper.wanted(now, false);
		run();
		assertEquals(2, sought);
		assertEquals(List.of(), asked);
	}

	// Moved without a net: the weather is of where it was, and is asked for
	// as soon as it may be.
	@Test
	public void movedItIsAskedForHoweverNewTheLastIs() {
		keeper.setTown(Town.PHONE);
		keeper.wanted(now, false);
		run();
		now += 50 * MINUTE;
		draw();
		assertEquals(1, asked.size());
		now += 30 * MINUTE;
		here = Town.phone(-18.14, 178.44);
		keeper.wanted(now + 30 * MINUTE, false);
		run();
		assertEquals(3f, temperature(), 0f);
		draw();
		assertEquals(2, asked.size());
		assertEquals(Town.phone(-18.1, 178.4), asked.get(1));
	}

	@Test
	public void aTownChosenWhileThePhoneIsSoughtIsTheOneAskedFor() {
		keeper.watch(() -> keeper.wanted(now, true));
		keeper.setTown(Town.PHONE);
		work.add(() -> keeper.setTown(TOKYO));
		run();
		assertEquals(TOKYO, keeper.town());
		assertEquals(TOKYO, asked.get(asked.size() - 1));
	}

	// As a picture that runs and reads both: each minute, and when the
	// keeper tells.
	@Test
	public void thePhoneIsLookedForOnlyAsOftenAsTheWeatherIsAsked() {
		keeper.watch(() -> {
			keeper.wanted(now, true);
			keeper.wanted(now, false);
		});
		// The service takes three seconds.
		meanwhile = () -> now += 3000;
		keeper.setTown(Town.PHONE);
		draw();
		long start = now - now % MINUTE;
		for (int i = 1; i <= 6 * 60 + 10; ++i) {
			now = start + i * MINUTE;
			keeper.wanted(now, false);
			draw();
		}
		assertEquals(7, asked.size());
		assertEquals(7, sought);
	}

	// Nothing that waits for the keeper's thread has run: so it is where the
	// process ends now.
	@Test
	public void turnedOffItIsGoneBeforeAnythingElseRuns() {
		keeper.setTown(TOKYO);
		draw();
		assertTrue(file.exists());
		keeper.wanted(now + HOUR, true);
		keeper.setTown(null);
		assertEquals(0, folder.getRoot().list().length);
		work.clear();
		assertNull(keeper().town());
	}

	@Test
	public void turnedOffWhileItLooksOrAsksNothingIsWrittenBack() {
		for (boolean looks : new boolean[]{true, false}) {
			keeper.setTown(Town.PHONE);
			draw();
			assertTrue(file.exists());
			Runnable off = () -> {
				keeper.setTown(null);
				assertEquals("at once", 0, folder.getRoot().list().length);
			};
			if (looks) {
				searching = off;
			} else {
				meanwhile = off;
			}
			int before = asked.size();
			now += 2 * HOUR;
			draw();
			assertEquals(looks ? 0 : 1, asked.size() - before);
			assertEquals(0, folder.getRoot().list().length);
			assertNull(keeper().town());
			searching = meanwhile = () -> {
			};
		}
	}
}
