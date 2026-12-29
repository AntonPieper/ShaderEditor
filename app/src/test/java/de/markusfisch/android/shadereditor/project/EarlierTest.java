package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

// Thinning against the model it was designed with (reports/keep/back-3,
// src/play.ts, with no seconds, 12 MB and 24 pictures): earlier-weeks.txt.gz
// holds every picture its made-up and recorded weeks of Zen garden and
// Tinderbox took, "i t run w took pinned nextChange nextInput" (ms, -1 none),
// "p" for marking the last as left, and "= " the pictures left at the end.
public class EarlierTest {
	private static final class Taken {
		int i;
		long t;
		long run;
		long w;
		boolean took;
		boolean left;
		boolean was;
		long nextChange;
		long nextInput;
	}

	@Test
	public void theSameWeeksLeaveTheSamePictures() throws IOException {
		int weeks = 0;
		List<Taken> taken = new ArrayList<>();
		try (var in = new BufferedReader(new InputStreamReader(
				new GZIPInputStream(getClass().getResourceAsStream(
						"/earlier-weeks.txt.gz")), StandardCharsets.UTF_8))) {
			String title = "";
			for (String line; (line = in.readLine()) != null; ) {
				if (line.startsWith("#")) {
					title = line;
					taken.clear();
				} else if (line.startsWith("=")) {
					List<String> left = new ArrayList<>();
					for (Taken one : taken) {
						left.add(Integer.toString(one.i));
					}
					assertEquals(title, line.substring(2),
							String.join(" ", left));
					++weeks;
				} else if (line.equals("p")) {
					pin(taken, taken.get(taken.size() - 1));
				} else {
					take(taken, line.split(" "));
				}
			}
		}
		assertEquals(6, weeks);
	}

	private static void take(List<Taken> taken, String[] line) {
		var one = new Taken();
		one.i = Integer.parseInt(line[0]);
		one.t = Long.parseLong(line[1]);
		one.run = Long.parseLong(line[2]);
		one.w = Long.parseLong(line[3]);
		one.took = line[4].equals("1");
		one.nextChange = Long.parseLong(line[6]);
		one.nextInput = Long.parseLong(line[7]);
		Taken last = taken.isEmpty() ? null : taken.get(taken.size() - 1);
		if (last == null || last.i != one.i) {
			taken.add(one);
			last = one;
		}
		if (line[5].equals("1")) {
			pin(taken, last);
		}
		thin(taken, one.t, one.run);
	}

	// One is marked: the one marked before counts as one that was.
	private static void pin(List<Taken> taken, Taken marked) {
		for (Taken one : taken) {
			if (one.left && one != marked) {
				one.left = false;
				one.was = true;
			}
		}
		marked.left = true;
	}

	private static void thin(List<Taken> taken, long now, long run) {
		var earlier = new Earlier();
		earlier.run = run;
		Map<Integer, Long> lengths = new HashMap<>();
		Map<String, KeptStore.Value> current = null;
		for (int k = 0; k < taken.size(); ++k) {
			Taken one = taken.get(k);
			lengths.put(one.i, one.w);
			var values = new HashMap<String, KeptStore.Value>();
			values.put("x", new KeptStore.Value(Integer.toString(one.i), 0));
			if (k == taken.size() - 1) {
				current = values;
				continue;
			}
			long stood = until(one.nextChange, now) - one.t;
			long quiet = one.took
					? until(one.nextInput, now) - one.t : 0;
			var shot = new Earlier.Shot(one.i, one.t, one.run,
					Math.max(0, stood), Math.max(0, quiet), one.left, values,
					null);
			shot.was = one.was;
			earlier.shots.add(shot);
		}
		earlier.thin(current, now,
				value -> lengths.get(Integer.parseInt(value.content())), id -> 0);
		List<Integer> stays = new ArrayList<>();
		for (var shot : earlier.shots) {
			stays.add(shot.id);
		}
		stays.add(taken.get(taken.size() - 1).i);
		for (int k = taken.size() - 1; k >= 0; --k) {
			if (!stays.contains(taken.get(k).i)) {
				taken.remove(k);
			}
		}
		assertTrue(taken.size() <= Earlier.MOST_PICTURES);
	}

	private static long until(long next, long now) {
		return next < 0 ? now : Math.min(next, now);
	}
}
