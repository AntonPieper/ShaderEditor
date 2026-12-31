package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;

import android.app.Application;
import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaDataSource;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import androidx.lifecycle.LifecycleOwner;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowMediaCodec;
import org.robolectric.shadows.ShadowMediaExtractor;
import org.robolectric.shadows.util.DataSource;
import org.robolectric.util.ReflectionHelpers;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.hardware.SoundPlayer;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;

// The end of a song as Android's decoders tell it, by their source, from
// the file to what a picture reads of it, which waits for the decoder: so
// nothing here depends on how fast either is.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class,
		shadows = SongLoopTest.Extractor.class)
public class SongLoopTest {
	private static final int BLOCK = SoundPlayer.BLOCK;
	private static final int RATE = 48000;
	// No whole number of blocks, nor of a decoder's frames.
	private static final int PAIRS = 10007;

	// Robolectric's stays where it is.
	@Implements(MediaExtractor.class)
	public static class Extractor extends ShadowMediaExtractor {
		// No frame has a time, so no length is counted.
		@Implementation
		protected long getSampleTime() {
			return -1;
		}

		@Implementation
		protected void seekTo(long micros, int mode) {
			assertEquals(0, micros);
			int[] at = ReflectionHelpers.getField(this,
					"trackSampleReadPositions");
			Arrays.fill(at, 0);
		}
	}

	// Gives what it holds; empty input is the end of the song, after which
	// it begins as if anew, as after a flush.
	private static abstract class Decoder
			implements ShadowMediaCodec.CodecConfig.Codec {
		byte[] held;

		@Override
		public void process(ByteBuffer in, ByteBuffer out) {
			if (in.hasRemaining()) {
				var bytes = new byte[in.remaining()];
				in.get(bytes);
				frame(bytes, out);
			} else {
				end(out);
				held = null;
			}
		}

		abstract void frame(byte[] frame, ByteBuffer out);

		abstract void end(ByteBuffer out);
	}

	private static final class Host implements EngineHost, SoundPlayer.Opener {
		@NonNull
		@Override
		public SoundPlayer.Opener speaker() {
			return this;
		}

		@Override
		public int rate() {
			return RATE;
		}

		@Nullable
		@Override
		public SoundPlayer.Speaker open(
				@NonNull Consumer<SoundPlayer.Loss> lost) {
			throw new AssertionError("nobody listens");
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

	private final EngineSound sound = new EngineSound(new Host(),
			new EngineInputs(), () -> {
		throw new AssertionError("a song needs no context");
	}, () -> {
	}, why -> {
	});

	@After
	public void end() {
		sound.end();
		ShadowMediaCodec.clearCodecs();
		ShadowMediaExtractor.reset();
	}

	private static short left(int pair) {
		return (short) (pair * 7919L % 60000 - 30000);
	}

	private void show(String type, int rate, int frame, int before,
			Decoder decoder) {
		var format = new MediaFormat();
		format.setString(MediaFormat.KEY_MIME, type);
		format.setInteger(MediaFormat.KEY_SAMPLE_RATE, rate);
		format.setInteger(MediaFormat.KEY_CHANNEL_COUNT, 2);
		format.setInteger("pcm-encoding", AudioFormat.ENCODING_PCM_16BIT);
		var bytes = ByteBuffer.allocate(4 * (before + PAIRS))
				.order(ByteOrder.nativeOrder());
		bytes.position(4 * before);
		for (int i = 0; i < PAIRS; ++i) {
			bytes.putShort(left(i)).putShort((short) -left(i));
		}
		ShadowMediaExtractor.addTrack(DataSource.toDataSource(
				(MediaDataSource) null), format, bytes.array());
		ShadowMediaCodec.addDecoder(type, new ShadowMediaCodec.CodecConfig(
				4 * frame, 8 * frame, decoder));
		var song = new byte[1000];
		song[0] = song[1] = (byte) 0xff;
		var main = "\n#pragma se sound \"song\"\nvoid main() {}\n"
				.getBytes(StandardCharsets.UTF_8);
		var prepared = Preparation.prepare(new ProjectFiles() {
			@Override
			public Read read(ProjectPath path) {
				return path.equals(path("song")) ? new Content(song, "song")
						: path.equals(path("main.frag"))
						? new Content(main, "main") : null;
			}
		}, path("main.frag"), ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertEquals(List.of(), prepared.diagnostics());
		sound.setRead(true);
		sound.show(new PlanShader(prepared, 1f, "fix"), true, null);
	}

	// Three rounds and more without a pair unseen; the last silent ones of
	// each are silence.
	private void assertLoops(int silent) {
		// Until it is built, the time goes on without it.
		while (sound.runs() == null) {
			Thread.yield();
		}
		int most = 2 * BLOCK;
		var left = new float[most];
		var right = new float[most];
		int from = 0;
		int before = 0;
		int goal = 0;
		while (before < from + 3 * PAIRS) {
			// Until it begins no step counts, so they are small ones; then a
			// block each, once the one before is there, or almost, as seconds
			// are rounded.
			boolean came = before > 0 && before + 2 >= goal;
			goal = came ? before + BLOCK : goal;
			int heard = sound.heard(Playback.Draw.FRAME, before == 0
					? 1f / RATE : came ? BLOCK / (float) RATE : 1e-12f);
			assertEquals(List.of(), sound.problems());
			if (heard == before) {
				Thread.yield();
				continue;
			}
			sound.newest(left, right);
			if (heard - before > most) {
				// The small ones may have been many.
				from = heard;
				before = heard - most;
			}
			// After it faded in.
			for (int i = Math.max(before, 2 * BLOCK); i < heard; ++i) {
				int in = i % PAIRS;
				float pair = in < PAIRS - silent ? left(in) / 32768f : 0f;
				assertEquals("at " + i, pair, left[most - heard + i], 1e-4f);
				assertEquals("at " + i, -pair, right[most - heard + i],
						1e-4f);
			}
			before = heard;
		}
	}

	// SoftMP3, C2SoftMp3Dec: a delay of 529 pairs, cut from the first
	// frame, and as many silent ones with the end.
	@Test
	public void anMp3IsHeardOverAndOver() {
		show("audio/mpeg", RATE, 1152, 0, new Decoder() {
			@Override
			void frame(byte[] frame, ByteBuffer out) {
				if (held != null) {
					out.put(held);
				}
				int whole = Math.max(0, frame.length - 4 * 529);
				out.put(frame, 0, whole);
				held = Arrays.copyOfRange(frame, whole, frame.length);
			}

			@Override
			void end(ByteBuffer out) {
				out.put(new byte[held.length]);
			}
		});
		assertLoops(529);
	}

	// SoftAAC2: nothing for the first frame, and the last one with the end.
	@Test
	public void anM4aIsHeardOverAndOver() {
		show("audio/mp4a-latm", RATE, 1024, 0, new Decoder() {
			@Override
			void frame(byte[] frame, ByteBuffer out) {
				if (held != null) {
					out.put(held);
				}
				held = frame;
			}

			@Override
			void end(ByteBuffer out) {
				out.put(held);
			}
		});
		assertLoops(0);
	}

	// SoftOpus: the end alone; here nothing for the first packet, as Vorbis.
	@Test
	public void anOggIsHeardOverAndOver() {
		show("audio/vorbis", RATE, 1024, 1024, new Decoder() {
			@Override
			void frame(byte[] frame, ByteBuffer out) {
				if (held != null) {
					out.put(frame);
				}
				held = frame;
			}

			@Override
			void end(ByteBuffer out) {
			}
		});
		assertLoops(0);
	}

	@Test
	public void aBadHeaderIsSaidAtItsLine() {
		show("audio/raw", -2, 1024, 0, null);
		while (sound.problems().isEmpty()) {
			Thread.yield();
		}
		var problem = sound.problems().get(0);
		assertEquals(Said.Kind.SONG_NO_SOUND, problem.said().kind());
		assertEquals(path("main.frag"), problem.file());
		assertEquals(2, problem.line());
		assertNotNull(problem.message());
	}
}
