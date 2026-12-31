package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.hardware.Resampler;
import de.markusfisch.android.shadereditor.hardware.Song;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;

// Plays a sound file, over and over: decodes it as far ahead as the player
// has room, never the whole of it. A decoder that is late leaves a gap, and
// the song goes on after it.
final class SongMaker extends BlockMaker {
	private static final double MOST_MICROS = Song.MOST_MINUTES * 60e6;
	private static final int BLOCK = SoundPlayer.BLOCK;
	// A decoder needs some of what is before a place to be right there.
	private static final long BEFORE_MICROS = 100000;

	private final Song.Opener opener;
	private final int rate;
	private final Consumer<SoundPlayer.Loss> silenced;
	private final float[] block = new float[2 * BLOCK];
	// What was read, by where it was and its first bytes.
	@Nullable
	private ProjectPath path;
	private byte[] head;
	// All of it; null where it does not play, for the reason in problem.
	@Nullable
	private byte[] bytes;
	@Nullable
	private Said problem;
	// Only while it is heard or read: Android has few decoders.
	@Nullable
	private Song song;
	@Nullable
	private Resampler resampler;
	// As the file says, and once it was decoded through as it is.
	private volatile double micros;
	// The first sample of the next block, if nothing jumps, and how many
	// pairs of it are made.
	private long due;
	private int filled;
	// Where in the song the piece that comes next is wanted; -1 where it
	// follows the one before.
	private long target;
	// Pairs decoded before that place, still to be left out.
	private long skip;
	// Decoded since the beginning of the song, or -1 where it was not
	// decoded from there.
	private long decoded;
	// Whether the song began again and gave nothing yet.
	private boolean empty;
	private volatile boolean restarted;

	SongMaker(@NonNull EngineHost host, @NonNull Runnable told,
			@NonNull Consumer<SoundPlayer.Loss> silenced) {
		super(new SoundPlayer(host.speaker().patient(), silenced, false),
				told);
		opener = host.songs();
		rate = host.speaker().rate();
		this.silenced = silenced;
	}

	// Any thread. As SongPlace has it.
	double micros() {
		return micros;
	}

	// Any thread. Where in the song it is.
	double place() {
		double place = player.at() * 1e6 / rate;
		double micros = this.micros;
		return micros > 0 ? place % micros : place;
	}

	// Any thread. It goes on from there.
	void playFrom(double micros) {
		player.startAt((long) (micros * rate / 1e6));
	}

	@Override
	void open() {
		player.setAhead(true);
	}

	@Override
	boolean makes() {
		return bytes != null;
	}

	@Override
	void close() {
		rest();
	}

	@Override
	void restart() {
		super.restart();
		restarted = true;
		player.wake();
	}

	// The same file is neither read nor begun anew, whatever else a build
	// changed.
	@Override
	void take(@Nullable Offer offer) {
		// Cleared only where it was seen: a start asked in between stays.
		boolean anew = restarted;
		if (anew) {
			restarted = false;
		}
		if (offer != null || anew && problem != null) {
			var at = asked.picture().sound().song();
			var file = asked.shader().preparation().files().get(at);
			boolean same = at.equals(path) &&
					Arrays.equals(head, file.bytes());
			// The first may have been told where to begin.
			if (offer != null && offer.restarts() ||
					!same && path != null) {
				player.restart();
			}
			if (!same || problem != null && !lasts(problem)) {
				rest();
				path = at;
				head = file.bytes();
				read(file);
			}
			setReady(makes());
			if (problem != null) {
				fail(List.of(atLine(ProjectDiagnostic.Severity.ERROR,
						problem)));
			} else {
				tell(List.of());
				tellRuns(true);
			}
		}
		if (!isWanted()) {
			rest();
		}
	}

	// Whether the file itself is why. Anything else may be over: a storage
	// that was gone, a decoder another app held.
	private static boolean lasts(@NonNull Said problem) {
		return switch (problem.kind()) {
			case SONG_LARGE, SONG_LONG, SONG_NO_SOUND -> true;
			default -> false;
		};
	}

	private void read(@NonNull ProjectFiles.Content file) {
		bytes = null;
		micros = 0;
		var all = file.all();
		if (all instanceof ProjectFiles.Content content) {
			bytes = content.bytes();
			problem = begin();
			if (problem != null) {
				rest();
				bytes = null;
			}
		} else {
			problem = FileKind.unreadSound(path, all);
		}
	}

	// Why it does not play here, or null.
	@Nullable
	private Said begin() {
		try {
			song = opener.open(bytes);
		} catch (Song.Unplayable e) {
			return e.codec == null
					? Said.of(Said.Kind.SONG_NO_SOUND, path.toString())
					: Said.of(Said.Kind.SONG_NO_CODEC, path.toString(),
							e.codec);
		} catch (IllegalStateException e) {
			return Said.of(Said.Kind.NO_SOUND, String.valueOf(
					e.getMessage()));
		}
		if (micros == 0) {
			micros = song.micros();
		}
		due = -1;
		return micros > MOST_MICROS ? tooLong() : null;
	}

	@NonNull
	private Said tooLong() {
		return Said.of(Said.Kind.SONG_LONG, path.toString(),
				"" + Song.MOST_MINUTES);
	}

	private void rest() {
		if (song != null) {
			song.close();
			song = null;
		}
	}

	@Override
	void make(long first) {
		try {
			if (song == null) {
				problem = begin();
				if (problem != null) {
					stop(problem);
					return;
				}
			}
			if (first != due) {
				jump(first);
			}
			while (filled < BLOCK) {
				// Without more the thread asks again, and hears of a jump or
				// the end meanwhile.
				if (resampler == null || (filled += resampler.take(block,
						filled, BLOCK - filled)) < BLOCK) {
					if (!decode()) {
						return;
					}
				}
			}
		} catch (IllegalArgumentException | IllegalStateException e) {
			// What MediaCodec and MediaExtractor throw.
			stop(Said.of(Said.Kind.SOUND_STOPPED, String.valueOf(
					e.getMessage())));
			return;
		}
		player.put(first, block, false);
		due = first + BLOCK;
		filled = 0;
	}

	private void stop(@NonNull Said why) {
		rest();
		bytes = null;
		problem = why;
		setReady(false);
		silenced.accept(SoundPlayer.Loss.FAILED);
		fail(List.of(atLine(ProjectDiagnostic.Severity.ERROR, why)));
	}

	private void jump(long first) {
		double place = first * 1e6 / rate;
		target = Math.round(micros > 0 ? place % micros : place);
		song.seek(Math.max(0, target - BEFORE_MICROS));
		resampler = null;
		decoded = target == 0 ? 0 : -1;
		empty = false;
		due = first;
		filled = 0;
	}

	// The next piece; false where none is ready.
	private boolean decode() {
		var piece = song.read();
		if (piece == null) {
			return false;
		}
		int count = piece.pairs().length / 2;
		if (count == 0) {
			again();
			return true;
		}
		empty = false;
		// Of a file that did not say how long it is.
		if (piece.micros() > MOST_MICROS) {
			stop(tooLong());
			return false;
		}
		if (target >= 0) {
			skip = Math.max(0, Math.round((target - piece.micros()) *
					(piece.rate() / 1e6)));
			target = -1;
		}
		if (resampler == null || resampler.from() != piece.rate()) {
			resampler = new Resampler(piece.rate(), rate);
		}
		if (decoded >= 0) {
			decoded += count;
		}
		int before = (int) Math.min(skip, count);
		skip -= before;
		resampler.add(piece.pairs(), before);
		return true;
	}

	// From its end to its beginning, without a pair between them.
	private void again() {
		if (empty) {
			throw new IllegalStateException("no samples");
		}
		if (decoded > 0) {
			micros = decoded * 1e6 / resampler.from();
		}
		song.seek(0);
		decoded = 0;
		skip = 0;
		target = -1;
		empty = true;
	}
}
