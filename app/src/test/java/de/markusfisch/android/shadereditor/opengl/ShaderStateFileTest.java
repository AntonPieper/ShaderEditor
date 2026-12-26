package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.core.util.Consumer;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.Said;

// What a file of a shader's state holds, and what is refused of one. That
// an engine goes on from it: StateFromFileTest.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ShaderStateFileTest {
	private static final long MOST = 1 << 20;
	private static final String FROM = "Tinderbox/main.frag";
	// The magic number and the version.
	private static final int HEAD = 12;

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();
	private final Random random = new Random(1);

	@Test
	public void everyFormatWithItsLevelsComesBackAsItWas() throws Exception {
		for (var format : Format.values()) {
			var past = past(9, 5, 0b101, 3, format, true);
			var back = read(file(past)).pasts().get(0);
			assertEquals(past.file(), back.file());
			assertEquals(past.size(), back.size());
			assertEquals(past.formats(), back.formats());
			assertEquals(past.locations(), back.locations());
			assertArrayEquals(past.completed(), back.completed());
			assertArrayEquals(past.older(), back.older());
		}
		assertNull(read(file(past(1, 1, 1, 1, Format.R8, false)))
				.pasts().get(0).older());
	}

	@Test
	public void theClocksComeBack() throws Exception {
		var state = state(past(1, 1, 1, 1, Format.R8, false));
		var back = read(bytes(state));
		assertEquals(state.clock, back.clock);
		assertEquals(state.sample, back.sample);
		assertEquals(FROM, back.savedFrom());
		assertNull(state.savedFrom());
		var in = new FrameInputs();
		back.clocks.get(ProjectPath.of("sim.frag")).write(in, 1, in);
		assertEquals(2.5f, in.time, 0f);
		assertEquals(4, in.frame);
	}

	// A list reads no more of each.
	@Test
	public void itsBeginningTellsWhereItIsFrom() throws Exception {
		var file = file(past(256, 256, 1, 1, Format.RGBA8, false));
		assertEquals(FROM, ShaderStateFile.savedFrom(
				Arrays.copyOf(file, 4096)));
		assertNull(ShaderStateFile.savedFrom(Arrays.copyOf(file, HEAD)));
		assertNull(ShaderStateFile.savedFrom("#version 100".getBytes()));
		assertNull(ShaderStateFile.savedFrom(new byte[0]));
	}

	@Test
	public void aFileCutAnywhereIsRefused() throws Exception {
		var whole = file(past(4, 2, 1, 1, Format.RGBA8, true));
		for (int length = 0; length < whole.length; ++length) {
			assertRefused(length < 8 ? R.string.state_none
					: R.string.state_damaged, Arrays.copyOf(whole, length));
		}
	}

	// But where the packed bits still say the same.
	@Test
	public void aFileWithAnyByteChangedIsRefused() throws Exception {
		var whole = file(past(4, 2, 1, 1, Format.RGBA8, true));
		for (int at = 0; at < whole.length; ++at) {
			var changed = whole.clone();
			changed[at] ^= 0x10;
			try {
				assertArrayEquals(whole, bytes(read(changed)));
				// The checksum itself.
				assertTrue(at < whole.length - 4);
			} catch (StateRefused e) {
				// As it should be.
			}
		}
	}

	@Test
	public void anotherFileOrANewerOneIsRefused() throws Exception {
		assertRefused(R.string.state_none,
				"void main() { gl_FragColor = vec4(1.0); }".getBytes());
		var newer = file(past(1, 1, 1, 1, Format.R8, false));
		newer[HEAD - 1] = 2;
		// Whatever comes behind the version.
		assertRefused(R.string.state_newer, Arrays.copyOf(newer, HEAD));
	}

	// Each with a right checksum, as somebody would make it.
	@Test
	public void sizesThatLieAreRefused() throws Exception {
		var past = past(4, 2, 1, 1, Format.RGBA8, false);
		var file = file(past);
		// More and fewer rows than there are texels.
		assertRefused(R.string.state_damaged, resized(file, 4, 3));
		assertRefused(R.string.state_damaged, resized(file, 4, 1));
		assertRefused(R.string.state_damaged, resized(file, 0, 2));
		assertRefused(R.string.state_damaged, resized(file, -4, -2));
		assertRefused(R.string.state_damaged,
				resized(file, Integer.MAX_VALUE, 2));
		// 16 GB, of which none is made.
		assertRefused(R.string.state_too_large, resized(file, 65536, 65536));
	}

	@Test
	public void aPassTwiceIsRefused() throws Exception {
		var once = state(past(4, 2, 1, 1, Format.RGBA8, false));
		assertRefused(R.string.state_damaged, bytes(new ShaderState(null,
				null, List.of(once.pasts().get(0),
				past(2, 2, 1, 2, Format.R8, false)), once.clocks, once.clock,
				once.sample, null)));
	}

	@Test
	public void whatTheHeapHasNoRoomForIsRefused() throws Exception {
		var file = file(past(16, 16, 1, 1, Format.RGBA32F, true));
		int bytes = 16 * 16 * 16 * 2;
		ShaderStateFile.read(new ByteArrayInputStream(file), bytes);
		var refused = assertThrows(StateRefused.class, () -> ShaderStateFile
				.read(new ByteArrayInputStream(file), bytes - 1));
		assertEquals(R.string.state_too_large, refused.text);
	}

	@Test
	public void withoutSpaceNoFileIsLeftAndItCanBeSavedAgain()
			throws Exception {
		var state = state(past(64, 64, 1, 1, Format.RGBA8, false));
		var store = new DirectoryProjectFiles(folder.getRoot());
		var path = ProjectPath.of("Castle.state");
		var refused = store.write(path, out -> ShaderStateFile.write(state, FROM,
				new OutputStream() {
					private int left = 5000;

					@Override
					public void write(int b) throws IOException {
						if (--left < 0) {
							throw new IOException("No space left on device");
						}
						out.write(b);
					}
				}), null);
		assertEquals(new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
				Said.of(Said.Kind.IO_ERROR_SAYS,
				"No space left on device")), refused);
		assertEquals(0, folder.getRoot().list().length);

		assertTrue(store.write(path, out -> ShaderStateFile.write(state, FROM, out),
				null) instanceof ProjectStore.Done);
		var content = (ProjectFiles.Content) store.read(path);
		assertArrayEquals(state.pasts().get(0).completed(),
				read(content.bytes()).pasts().get(0).completed());
	}

	// Frames and runs wrap in the shader too, after days of a fast loop.
	@Test
	public void aCountPast31BitsComesBack() throws Exception {
		var frame = new FrameInputs();
		var clock = new PassClock(0, 1 << 30);
		for (int i = 0; i < 3; ++i) {
			clock.advance(frame);
		}
		var state = state(past(1, 1, 1, 1, Format.R8, false));
		var file = bytes(new ShaderState(null, null, state.pasts(),
				Map.of(ProjectPath.of("sim.frag"), clock),
				new EngineInputs.Clock(2.5f, Integer.MIN_VALUE + 1,
						Integer.MIN_VALUE, .25f, 1f, 9f, .5f, 0), 0, null));
		var back = read(file);
		assertEquals(Integer.MIN_VALUE + 1, back.clock.frame());
		clock.advance(frame);
		clock.write(frame, 0, frame);
		int next = frame.frame;
		var on = PassClock.goOn(0, 1 << 30,
				back.clocks.get(ProjectPath.of("sim.frag")), back.clock);
		on.advance(frame);
		on.write(frame, 0, frame);
		assertEquals(next, frame.frame);
	}

	@Test
	public void aTargetIsNamedWithAllThatIsCompared() {
		var size = new RenderPlan.Size(216, 480);
		var one = List.of(Format.RGBA8);
		assertEquals("216 × 480 rgba8", StateRefused.target(size, 1, one, 1));
		assertEquals("216 × 480 1: rgba8 levels=3",
				StateRefused.target(size, 2, one, 3));
		assertEquals("216 × 480 0: rgba8, 2: r32ui", StateRefused.target(size,
				5, List.of(Format.RGBA8, Format.R32UI), 1));
	}

	// A file somebody made: outside of the folder is no pass of the shader.
	@Test
	public void aNameThatLeavesTheFolderStaysOneNoPassHas() {
		var past = past(1, 1, 1, 1, Format.R8, false);
		var out = new ShaderState.Past(ProjectPath.of("../../sim.frag"),
				past.size(), past.formats(), past.locations(),
				past.completed(), null, true);
		assertEquals("../../sim.frag", state(out)
				.runBy(ProjectPath.of("Pond/main.frag")).pasts().get(0)
				.file().toString());
	}

	// A small file may say it holds millions.
	@Test
	public void moreThanAThousandClocksOrPassesAreRefused() throws Exception {
		var one = state(past(1, 1, 1, 1, Format.R8, false));
		var clock = one.clocks.get(ProjectPath.of("sim.frag"));
		var clocks = new HashMap<ProjectPath, PassClock>();
		var pasts = new ArrayList<ShaderState.Past>();
		for (int i = 0; i < 1000; ++i) {
			var file = ProjectPath.of("pass" + i + ".frag");
			clocks.put(file, clock);
			var past = one.pasts().get(0);
			pasts.add(new ShaderState.Past(file, past.size(), past.formats(),
					past.locations(), past.completed(), null, true));
		}
		var back = read(bytes(new ShaderState(null, null, pasts, clocks,
				one.clock, 0, null)));
		assertEquals(1000, back.clocks.size());
		assertEquals(1000, back.pasts().size());

		var more = ProjectPath.of("more.frag");
		clocks.put(more, clock);
		assertRefused(R.string.state_damaged, bytes(new ShaderState(null,
				null, one.pasts(), clocks, one.clock, 0, null)));
		var past = one.pasts().get(0);
		pasts.add(new ShaderState.Past(more, past.size(), past.formats(),
				past.locations(), past.completed(), null, true));
		assertRefused(R.string.state_damaged, bytes(new ShaderState(null,
				null, pasts, one.clocks, one.clock, 0, null)));
	}

	@Test
	public void aClockNamedTwiceIsRefused() throws Exception {
		var one = state(past(1, 1, 1, 1, Format.R8, false));
		var clock = one.clocks.get(ProjectPath.of("sim.frag"));
		var two = bytes(new ShaderState(null, null, one.pasts(),
				Map.of(ProjectPath.of("one.frag"), clock,
						ProjectPath.of("two.frag"), clock), one.clock, 0,
				null));
		read(two);
		assertRefused(R.string.state_damaged, changed(two, data -> {
			int at = new String(data, StandardCharsets.ISO_8859_1)
					.indexOf("two.frag");
			System.arraycopy("one.frag".getBytes(StandardCharsets.US_ASCII),
					0, data, at, 8);
		}));
	}

	private static void assertRefused(int text, @NonNull byte[] file) {
		var refused = assertThrows(StateRefused.class, () -> read(file));
		assertEquals(text, refused.text);
	}

	@NonNull
	private static ShaderState read(@NonNull byte[] file) throws Exception {
		return ShaderStateFile.read(new ByteArrayInputStream(file), MOST);
	}

	// The file with another size of its only past, packed again.
	@NonNull
	private static byte[] resized(@NonNull byte[] file, int width, int height)
			throws IOException {
		return changed(file, data -> {
			// Behind the name said last, of the past.
			int at = new String(data, StandardCharsets.ISO_8859_1)
					.lastIndexOf("sim.frag") + 8;
			ByteBuffer.wrap(data).putInt(at, width).putInt(at + 4, height);
		});
	}

	@NonNull
	private static byte[] changed(@NonNull byte[] file,
			@NonNull Consumer<byte[]> change) throws IOException {
		byte[] data;
		try (var in = new InflaterInputStream(new ByteArrayInputStream(file,
				HEAD, file.length - HEAD))) {
			data = in.readAllBytes();
		}
		change.accept(data);
		var out = new ByteArrayOutputStream();
		out.write(file, 0, HEAD);
		try (var packed = new DeflaterOutputStream(out)) {
			packed.write(data);
		}
		return out.toByteArray();
	}

	@NonNull
	private static byte[] file(@NonNull ShaderState.Past past)
			throws IOException {
		return bytes(state(past));
	}

	@NonNull
	private static byte[] bytes(@NonNull ShaderState state)
			throws IOException {
		var out = new ByteArrayOutputStream();
		ShaderStateFile.write(state, FROM, out);
		return out.toByteArray();
	}

	@NonNull
	private static ShaderState state(@NonNull ShaderState.Past past) {
		var frame = new FrameInputs();
		frame.time = 2.5f;
		frame.timeDelta = .25f;
		var clock = new PassClock(0, 3);
		clock.advance(frame);
		clock.advance(frame);
		return new ShaderState(null, null, List.of(past),
				Map.of(ProjectPath.of("sim.frag"), clock),
				new EngineInputs.Clock(2.5f, 11, 10, .25f, 1f, 9f, .5f,
						9000000000L), 512, null);
	}

	@NonNull
	private ShaderState.Past past(int width, int height, int locations,
			int levels, @NonNull Format format, boolean held) {
		var size = new RenderPlan.Size(width, height);
		var formats = new Format[Integer.bitCount(locations)];
		Arrays.fill(formats, format);
		return new ShaderState.Past(ProjectPath.of("sim.frag"), size,
				List.of(formats), locations,
				texels(size, formats, levels),
				held ? texels(size, formats, levels) : null, true);
	}

	@NonNull
	private byte[][] texels(@NonNull RenderPlan.Size size,
			@NonNull Format[] formats, int levels) {
		var texels = new byte[formats.length * levels][];
		for (int i = 0; i < texels.length; ++i) {
			var level = size.level(i % levels);
			var format = formats[i / levels];
			texels[i] = new byte[level.width() * level.height() *
					format.channels * format.bits / 8];
			random.nextBytes(texels[i]);
		}
		return texels;
	}
}
