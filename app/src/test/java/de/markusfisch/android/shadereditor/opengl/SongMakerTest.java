package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.lifecycle.LifecycleOwner;

import org.junit.After;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.hardware.Song;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer.Loss;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;

// From the line of a sound file to the loudspeaker, with a decoder that is
// a reckoned song: on the left a tone, on the right how far it is. The
// loudspeaker takes a block when the test says so, and no test waits for a
// time.
public class SongMakerTest {
	private static final int BLOCK = SoundPlayer.BLOCK;
	private static final int OUT = 48000;
	// Whole waves of the tone, so that it goes on over the end.
	private static final int PAIRS = 30000;
	private static final int WAVE = 100;
	private static final float RIGHT = .8f;
	// What is decoded before a place, and more than that.
	private static final int BEFORE = 7000;

	// One for each thing that happened anywhere: a test looks again.
	private final Semaphore moved = new Semaphore(0);

	private final class Files implements ProjectFiles {
		final Map<ProjectPath, byte[]> files = new HashMap<>();
		final AtomicInteger songsRead = new AtomicInteger();
		volatile boolean gone;

		@Override
		public Read read(ProjectPath path) {
			if (path.toString().endsWith("mp3")) {
				songsRead.incrementAndGet();
				if (gone) {
					return new Failed("gone");
				}
			}
			var bytes = files.get(path);
			return bytes != null ? new Content(bytes, "r" + bytes.length)
					: null;
		}

		@Override
		public byte[] head(ProjectPath path, int count) {
			var bytes = files.get(path);
			return bytes == null ? null : java.util.Arrays.copyOf(bytes,
					Math.min(count, bytes.length));
		}
	}

	private final class Tone implements Song {
		final int rate;
		volatile long micros;
		volatile boolean stalled;
		volatile boolean breaks;
		volatile boolean closed;
		// Added to the time of each piece.
		volatile long later;
		// Where it was sent other than from its end to its beginning.
		final AtomicInteger jumps = new AtomicInteger();
		// The pairs given since, before the piece asked for now: whatever
		// blocks they make are with the player.
		volatile long given;
		private long next;
		private int at;
		private boolean ended;

		Tone(int rate) {
			this.rate = rate;
			// As some files say it, not quite right.
			micros = Math.round(PAIRS * 1e6 / rate) + 700;
		}

		@Override
		public long micros() {
			return micros;
		}

		@Override
		public void seek(long micros) {
			// Only some places can be begun at.
			at = (int) (micros * rate / 1000000) / 1152 * 1152;
			if (!ended) {
				given = next = 0;
				jumps.incrementAndGet();
			}
			ended = false;
			moved.release();
		}

		@Nullable
		@Override
		public Piece read() {
			if (breaks) {
				throw new IllegalStateException("broken");
			}
			given = next;
			moved.release();
			if (next >= host.stallsAt) {
				stalled = true;
				Thread.yield();
				return null;
			}
			int count = Math.min(1000, PAIRS - at);
			if (count <= 0) {
				ended = true;
				return Piece.END;
			}
			var pairs = new float[2 * count];
			for (int i = 0; i < count; ++i) {
				pairs[2 * i] = (float) left(at + i);
				pairs[2 * i + 1] = RIGHT * (at + i) / PAIRS;
			}
			var piece = new Piece(pairs, rate,
					Math.round(at * 1e6 / rate) + later);
			at += count;
			next += count;
			return piece;
		}

		@Override
		public void close() {
			closed = true;
			moved.release();
		}
	}

	private final class Host implements EngineHost, SoundPlayer.Opener,
			SoundPlayer.Speaker {
		final List<short[]> written = Collections.synchronizedList(
				new ArrayList<>());
		final List<Tone> opened = Collections.synchronizedList(
				new ArrayList<>());
		final Semaphore stands = new Semaphore(0);
		final Semaphore take = new Semaphore(0);
		final AtomicInteger closed = new AtomicInteger();
		volatile int songRate = 44100;
		volatile Song.Unplayable refuses;
		volatile boolean busy;
		volatile long micros;
		volatile boolean patient;
		// The pairs after which the decoder gives nothing for now.
		volatile long stallsAt = Long.MAX_VALUE;
		// A decoder opens once this is counted down.
		volatile CountDownLatch opens = new CountDownLatch(0);

		@NonNull
		@Override
		public Song.Opener songs() {
			return file -> {
				try {
					opens.await();
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
				if (refuses != null) {
					throw refuses;
				}
				if (busy) {
					throw new IllegalStateException("taken");
				}
				var tone = new Tone(songRate);
				if (micros != 0) {
					tone.micros = Math.max(0, micros);
				}
				opened.add(tone);
				return tone;
			};
		}

		Tone song() {
			return opened.get(opened.size() - 1);
		}

		@NonNull
		@Override
		public SoundPlayer.Opener speaker() {
			return this;
		}

		@Override
		public int soundRate() {
			return OUT;
		}

		@Override
		public int rate() {
			return OUT;
		}

		@NonNull
		@Override
		public SoundPlayer.Speaker open(@NonNull Consumer<Loss> lost) {
			return this;
		}

		@NonNull
		@Override
		public SoundPlayer.Opener patient() {
			patient = true;
			return this;
		}

		@Override
		public int buffer() {
			return 0;
		}

		@Override
		public boolean write(@NonNull short[] pairs) {
			written.add(pairs.clone());
			stands.release();
			moved.release();
			take.acquireUninterruptibly();
			return true;
		}

		@Override
		public long played() {
			return 0;
		}

		@Override
		public void close() {
			closed.incrementAndGet();
			moved.release();
		}

		@NonNull
		@Override
		public Context context() {
			throw new UnsupportedOperationException();
		}

		@Override
		public boolean onPermissionNeeded(@NonNull String permission,
				@NonNull Runnable granted, @NonNull Runnable denied) {
			throw new AssertionError(permission);
		}

		@Override
		public boolean onNotificationAccessNeeded() {
			return false;
		}

		@Nullable
		@Override
		public LifecycleOwner cameraOwner() {
			return null;
		}
	}

	private final Host host = new Host();
	private final Files files = new Files();
	private volatile Loss lost;
	private final EngineSound sound = new EngineSound(host,
			new EngineInputs(), () -> {
		throw new AssertionError("a song needs no context");
	}, moved::release, why -> {
		lost = why;
		moved.release();
	});
	// Blocks the loudspeaker took since the song began or jumped.
	private int taken;

	public SongMakerTest() {
		var song = new byte[100000];
		song[0] = song[1] = (byte) 0xff;
		files.files.put(path("Night drive.mp3"), song);
	}

	@After
	public void end() {
		sound.end();
		host.take.release(1000000);
	}

	private static double left(double pair) {
		return .5 * Math.sin(2 * Math.PI * pair / WAVE);
	}

	private void show(String code) {
		files.files.put(path("main.frag"), ("\n" +
				"#pragma se sound \"Night drive.mp3\"\n" + code +
				"\nvoid main() {}\n").getBytes(StandardCharsets.UTF_8));
		var prepared = Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertEquals(List.of(), prepared.diagnostics());
		sound.show(new PlanShader(prepared, 1f, "fix"), true, null);
	}

	private void until(BooleanSupplier happened) {
		while (!happened.getAsBoolean()) {
			moved.acquireUninterruptibly();
		}
	}

	// The loudspeaker takes what it is given until then.
	private void playUntil(BooleanSupplier happened) {
		while (!happened.getAsBoolean()) {
			if (host.stands.tryAcquire()) {
				host.take.release();
			} else {
				moved.acquireUninterruptibly();
			}
		}
	}

	// The loudspeaker takes so many, each when the song is further than that.
	private void play(int blocks) {
		for (int i = 0; i < blocks; ++i, ++taken) {
			until(() -> host.song().given * (double) OUT / host.songRate >
					(taken + 2) * BLOCK + BEFORE);
			host.stands.acquireUninterruptibly();
			host.take.release();
		}
	}

	// On before it is built: a song nobody wants yet has its decoder freed,
	// and is opened once more.
	private void hear(String code) {
		sound.setAudible(true);
		show(code);
		until(() -> !host.opened.isEmpty());
	}

	// The blocks taken, without silence and what fades to it, in as many
	// parts as that leaves.
	private List<List<short[]>> parts() {
		var parts = new ArrayList<List<short[]>>();
		boolean silent = true;
		for (var pairs : new ArrayList<>(host.written)) {
			if (pairs[2 * BLOCK - 1] == 0) {
				silent = true;
				continue;
			}
			if (silent) {
				parts.add(new ArrayList<>());
				silent = false;
			}
			parts.get(parts.size() - 1).add(pairs);
		}
		return parts;
	}

	// Of a part that begins at sample first: once it has faded in, it is
	// the song from there, over and over.
	private void assertSong(List<short[]> part, long first) {
		assertTrue("" + part.size(), part.size() > 3);
		for (int i = 2 * BLOCK; i < part.size() * BLOCK; ++i) {
			var pairs = part.get(i / BLOCK);
			double pair = (first + i) * (double) host.songRate / OUT;
			assertEquals("at " + i, left(pair),
					pairs[i % BLOCK * 2] / 32767.0, 3e-4);
			double in = pair % PAIRS;
			if (in > 30 && in < PAIRS - 30) {
				assertEquals("at " + i, RIGHT * in / PAIRS,
						pairs[i % BLOCK * 2 + 1] / 32767.0, 1e-4);
			}
		}
	}

	private void assertSaid(Said.Kind kind, String... values) {
		until(() -> Boolean.FALSE.equals(sound.runs()) &&
				!sound.problems().isEmpty());
		var problem = sound.problems().get(0);
		assertEquals(kind, problem.said().kind());
		assertEquals(ProjectDiagnostic.Severity.ERROR, problem.severity());
		assertEquals(path("main.frag"), problem.file());
		assertEquals(2, problem.line());
		for (var value : values) {
			assertTrue(problem.message(), problem.message().contains(value));
		}
	}

	@Test
	public void theLoudspeakerHoldsItLonger() {
		hear("");
		assertTrue(host.patient);
	}

	@Test
	public void isHeardOverAndOverWithoutAGap() {
		for (int rate : new int[]{44100, 48000}) {
			host.songRate = rate;
			host.written.clear();
			host.opened.clear();
			taken = 0;
			hear("");
			// Three times and more.
			play(3 * PAIRS / BLOCK + 60);
			assertEquals(1, parts().size());
			assertSong(parts().get(0), 0);
			assertEquals(1, host.song().jumps.get());
			assertEquals(OUT, sound.tapRate());
			sound.end();
			playUntil(() -> host.song().closed);
			playUntil(() -> host.closed.get() > 0);
			host.closed.set(0);
			host.stands.drainPermits();
		}
	}

	@Test
	public void aJumpLandsWithinABlock() {
		hear("");
		play(10);
		assertJump(1000, 3);
		// Not decoded through yet: the file says how long it is.
		assertJump(100000, BLOCK);
		taken = 0;
		play(3 * PAIRS / BLOCK);
		assertJump(400000, 3);
		assertEquals(1, host.opened.size());
	}

	// At most so many pairs off, from its first block on. Not to a block that
	// may be the next to be made: the decoder is not sent anywhere for it.
	private void assertJump(int to, int most) {
		int jumps = host.song().jumps.get();
		sound.goOnAt(to);
		until(() -> host.song().jumps.get() > jumps);
		taken = 0;
		play(20);
		var part = parts().get(parts().size() - 1);
		int first = (to + BLOCK - 1) / BLOCK * BLOCK;
		assertTrue(part.size() > 3);
		for (int i = 2 * BLOCK; i < part.size() * BLOCK; ++i) {
			double in = (first + i) * 44100.0 / OUT % PAIRS;
			if (in > BLOCK && in < PAIRS - BLOCK) {
				assertEquals("at " + i, in, part.get(i / BLOCK)
						[i % BLOCK * 2 + 1] / 32767.0 / RIGHT * PAIRS, most);
			}
		}
	}

	@Test
	public void pausedItStaysAndRestartBeginsAnew() {
		hear("");
		play(20);
		sound.setPaused(true);
		playUntil(() -> host.closed.get() == 1);
		int heard = parts().get(0).size();
		sound.setPaused(false);
		play(20);
		// The block it faded to silence with was heard too.
		assertSong(parts().get(1), (heard + 1) * BLOCK);
		assertEquals(1, host.opened.size());
		assertEquals(1, host.song().jumps.get());

		sound.restart();
		until(() -> host.song().jumps.get() == 2);
		taken = 0;
		play(20);
		assertSong(parts().get(2), 0);
	}

	// Also one told before the song was first looked at, as after a turn.
	@Test
	public void itGoesOnFromThePlaceItIsGiven() {
		// Told while the decoder opens: no block of the beginning can be
		// made before it.
		host.opens = new CountDownLatch(1);
		sound.setAudible(true);
		show("");
		sound.playSongFrom(40 * BLOCK * 1e6 / OUT);
		host.opens.countDown();
		until(() -> !host.opened.isEmpty());
		// Not playUntil: a loudspeaker that runs ahead of the maker leaves
		// gaps, and the part stays short.
		play(24);
		assertSong(parts().get(0), 40 * BLOCK);
		var song = sound.song();
		assertEquals(path("Night drive.mp3"), song.file());
		assertEquals(PAIRS * 1e6 / host.songRate, song.micros(), 1000);
		assertTrue("" + song.at(), song.at() >= 40 * BLOCK * 1e6 / OUT);
		assertTrue(song.filmed());
	}

	// As an engine that draws again what was played.
	@Test
	public void itBeginsWhereAnotherEngineWas() {
		sound.beginAt(40 * BLOCK);
		hear("");
		// The state it goes on from says the same place.
		sound.goOnAt(40 * BLOCK);
		play(24);
		assertSong(parts().get(0), 40 * BLOCK);
	}

	@Test
	public void aSlowDecoderLeavesSilenceAndTheSongGoesOn() {
		// Less than the player has room for: all that is made of it is with
		// the player before the loudspeaker takes any, so the only silence
		// after the song began is the decoder's.
		host.stallsAt = 20000;
		hear("");
		until(() -> host.song().stalled);
		// All that was made is heard, and then nothing.
		playUntil(() -> host.written.size() > 30 &&
				host.written.get(host.written.size() - 2)[2 * BLOCK - 1] == 0 &&
				host.written.get(host.written.size() - 1)[2 * BLOCK - 1] == 0);
		int heard = parts().get(0).size();
		assertNull(lost);
		assertEquals(Boolean.TRUE, sound.runs());
		host.stallsAt = Long.MAX_VALUE;
		taken = heard;
		play(20);
		assertEquals(2, parts().size());
		assertSong(parts().get(1), (long) heard * BLOCK);
	}

	@Test
	public void aBuildAfterAnEditNeitherReadsNorBeginsItAnew() {
		hear("");
		play(20);
		show("uniform float time;");
		play(20);
		show("uniform vec2 resolution;");
		play(20);
		assertEquals(1, files.songsRead.get());
		assertEquals(1, host.opened.size());
		assertEquals(1, host.song().jumps.get());
		assertEquals(1, parts().size());
		assertSong(parts().get(0), 0);
	}

	@Test
	public void anotherFileOfTheNameIsReadAndBegins() {
		hear("");
		play(20);
		files.files.get(path("Night drive.mp3"))[100] = 1;
		show("");
		until(() -> host.opened.size() == 2 && host.song().jumps.get() == 1);
		assertTrue(host.opened.get(0).closed);
		assertEquals(2, files.songsRead.get());
		taken = 0;
		play(20);
		assertSong(parts().get(1), 0);
	}

	// As the wallpaper has it, whose picture reads what nobody hears.
	@Test
	public void unheardItIsDecodedOnlyWhileThePictureReadsIt() {
		show("");
		until(() -> Boolean.TRUE.equals(sound.runs()));
		until(() -> host.song().closed);
		assertEquals(0, host.song().jumps.get());

		sound.setRead(true);
		until(() -> host.opened.size() == 2 && host.song().given > 10000);
		assertEquals(0, host.written.size());
		assertFalse(host.song().closed);

		sound.setHidden(true);
		until(() -> host.song().closed);
		sound.setHidden(false);
		// What was made before is shown first.
		while (host.opened.size() < 3) {
			sound.heard(Playback.Draw.FRAME, .1f);
			Thread.yield();
		}
		assertEquals(1, files.songsRead.get());

		sound.end();
		until(() -> host.song().closed);
	}

	@Test
	public void aBuildWithoutItFreesTheDecoder() {
		hear("");
		play(5);
		files.files.put(path("main.frag"), "void main() {}".getBytes(
				StandardCharsets.UTF_8));
		sound.show(new PlanShader(Preparation.prepare(files,
				path("main.frag"), ProjectLimits.DEFAULT, BuiltinNames.ALL),
				1f, "fix"), true, null);
		playUntil(() -> host.song().closed && host.closed.get() == 1);
		assertEquals(Boolean.FALSE, sound.runs());
		assertEquals(0, sound.tapRate());
	}

	@Test
	public void whatCannotBePlayedIsSaidAtItsLine() {
		host.refuses = new Song.Unplayable(null, null);
		show("");
		assertSaid(Said.Kind.SONG_NO_SOUND, "Night drive.mp3");
		// Not asked again for an edit that changed nothing of it.
		show("uniform float time;");
		assertSaid(Said.Kind.SONG_NO_SOUND);
		assertEquals(1, files.songsRead.get());
	}

	@Test
	public void aCodecThePhoneLacksIsSaid() {
		host.refuses = new Song.Unplayable("audio/ac4", null);
		show("");
		assertSaid(Said.Kind.SONG_NO_CODEC, "Night drive.mp3", "audio/ac4");
	}

	@Test
	public void aSongTooLongIsSaid() {
		host.micros = 15 * 60000000L + 1;
		show("");
		assertSaid(Said.Kind.SONG_LONG, "15 minutes");
		assertTrue(host.song().closed);
	}

	@Test
	public void aSongThatDoesNotSayItsLengthEndsAtTheLimit() {
		host.micros = -1;
		host.songRate = 1000;
		sound.setRead(true);
		show("");
		assertPlays();
		host.song().later = 15 * 60000000L;
		playUnheardUntil(() -> !sound.problems().isEmpty());
		assertSaid(Said.Kind.SONG_LONG, "15 minutes");
		assertTrue(host.song().closed);
		// The file is why, so it is not tried again.
		sound.restart();
		show("uniform float time;");
		assertSaid(Said.Kind.SONG_LONG);
		assertEquals(1, host.opened.size());
	}

	private void playUnheardUntil(BooleanSupplier happened) {
		while (!happened.getAsBoolean()) {
			sound.heard(Playback.Draw.FRAME, .1f);
			Thread.yield();
		}
	}

	@Test
	public void whatPassesIsTriedAgainByABuildAndByRestart() {
		files.gone = true;
		show("");
		assertSaid(Said.Kind.NOT_READ_SAYS, "gone");
		show("uniform float time;");
		until(() -> files.songsRead.get() == 2);
		assertSaid(Said.Kind.NOT_READ_SAYS, "gone");
		files.gone = false;
		sound.restart();
		assertPlays();

		// The decoder is asked for once it is heard again.
		until(() -> host.song().closed);
		host.busy = true;
		sound.setAudible(true);
		until(() -> lost == Loss.FAILED);
		assertSaid(Said.Kind.NO_SOUND, "taken");
		host.busy = false;
		show("uniform vec2 resolution;");
		assertPlays();

		host.refuses = new Song.Unplayable("audio/ac4", null);
		files.files.get(path("Night drive.mp3"))[100] = 1;
		show("");
		assertSaid(Said.Kind.SONG_NO_CODEC);
		host.refuses = null;
		sound.restart();
		assertPlays();
	}

	private void assertPlays() {
		until(() -> Boolean.TRUE.equals(sound.runs()) &&
				sound.problems().isEmpty());
	}

	@Test
	public void aFileTooLargeIsSaid() {
		var large = new byte[FileKind.SOUND_MOST + 1];
		large[0] = (byte) 0xff;
		files.files.put(path("Night drive.mp3"), large);
		show("");
		assertSaid(Said.Kind.SONG_LARGE, "15 MB");
		assertEquals(0, host.opened.size());
	}

	@Test
	public void aDecoderThatBreaksIsSaidAndTriedAgainWithTheNextBuild() {
		hear("");
		play(5);
		host.song().breaks = true;
		playUntil(() -> lost == Loss.FAILED);
		assertSaid(Said.Kind.SOUND_STOPPED, "broken");
		assertTrue(host.song().closed);
		show("uniform float time;");
		until(() -> Boolean.TRUE.equals(sound.runs()));
		assertEquals(List.of(), sound.problems());
	}
}
