package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.Said;

// The exact numbers of a pass and the file they go out in.
public class PassValuesTest extends StateFixture {
	private PassValues read(PassValues.Pass pass) {
		var read = new ArrayList<PassValues>();
		engine.readValues("main.frag", pass, read::add);
		assertEquals(1, read.size());
		return read.get(0);
	}

	private boolean rounded() {
		var taken = new ArrayList<ShaderEngine.Screenshot>();
		engine.takePicture("main.frag", taken::add);
		return taken.get(0).rounded();
	}

	@Test
	public void everyExactFormatIsReadAsThePassHoldsIt() throws IOException {
		for (String format : new String[]{"rgba16f", "r16f", "rg16f",
				"rgba32f", "r32f", "rg32f"}) {
			engine = engine();
			show(sim("#pragma se output format=" + format), 3);
			assertTrue(format, rounded());
			float[] pixels = write(format, completed());
			int draws = device.draws.size();
			var values = read(null);
			assertNull(format, values.problem());
			assertEquals("sim.frag", values.of().file().toString());
			// Nothing moves on for it.
			assertEquals(draws, device.draws.size());
			var out = new ByteArrayOutputStream();
			values.write(out);
			var file = new File(out.toByteArray());
			assertEquals(8, file.width);
			assertEquals(4, file.height);
			int channels = values.format().channels;
			for (int i = 0; i < pixels.length; ++i) {
				int c = i % 4;
				if (c < channels) {
					int bits = Float.floatToRawIntBits(pixels[i]);
					assertEquals(format, values.format().bits == 16
									? ShaderState.half(bits) & 0xffff : bits,
							file.at(c, i / 4 % 8, 3 - i / 32));
				}
			}
		}
	}

	@Test
	public void wholeNumbersAreExactToo() {
		show(prepare("main.frag", lines("#version 300 es",
						"#pragma se input \"ids.frag\"",
						"uniform highp usampler2D ids;",
						"out highp vec4 color;",
						"void main() { color = vec4(texelFetch(ids, " +
								"ivec2(0), 0)); }"),
				"ids.frag", lines("#version 300 es", "out highp uvec2 id;",
						"void main() { id = uvec2(7u); }")), 1);
		assertTrue(rounded());
		assertEquals(Format.RG32UI, read(null).format());
	}

	@Test
	public void eightBitsAreNotOffered() {
		show(sim(""), 2);
		assertFalse(rounded());
		assertEquals(Said.of(Said.Kind.FILE_CHANGED),
				read(null).problem());
	}

	@Test
	public void ofSeveralPassesTheOneAskedForIsReadAtItsSize() {
		show(prepare("main.frag", lines("#pragma se output format=rgba16f",
						"#pragma se input \"half.frag\"",
						"uniform sampler2D half_;",
						"void main() { gl_FragColor = texture2D(half_, " +
								"vec2(0.0)); }"),
				"half.frag", lines("#pragma se pass scale=0.5",
						"#pragma se output format=rgba32f",
						"void main() { gl_FragColor = vec4(2.0); }")), 2);
		var all = read(null);
		assertNull(all.texels());
		assertNull(all.problem());
		assertEquals(List.of("half.frag 4x2", "main.frag 8x4"),
				all.passes().stream().map(pass -> pass.file() + " " +
						pass.width() + "x" + pass.height()).toList());
		var half = read(all.passes().get(0));
		assertEquals(4 * 2 * 16, half.texels().length);
		assertEquals(Format.RGBA32F, half.format());
		// The one on the screen is drawn once more into its texture.
		assertEquals(8 * 4 * 8, read(all.passes().get(1)).texels().length);
	}

	@Test
	public void onlyTheExactOutVariablesAreOfferedByName() {
		String head = "#version 300 es\nprecision highp float;";
		show(prepare("main.frag", lines(head,
						"#pragma se input \"two.frag\" output=flow",
						"uniform sampler2D flow;",
						"#pragma se input \"two.frag\" output=ink",
						"uniform sampler2D ink;",
						"#pragma se input \"two.frag\" output=tint",
						"uniform sampler2D tint;", "out vec4 color;",
						"void main() { color = texelFetch(flow, ivec2(0), 0)" +
								" + texelFetch(ink, ivec2(0), 0)" +
								" + texelFetch(tint, ivec2(0), 0); }"),
				"two.frag", lines(head, "#pragma se output format=rgba16f",
						"layout(location = 0) out vec4 flow;",
						"layout(location = 1) out vec4 tint;",
						"#pragma se output format=rgba32f",
						"layout(location = 2) out vec4 ink;",
						"void main() { flow = vec4(1.0); ink = flow; " +
								"tint = flow; }")), 1);
		assertEquals(List.of("flow", "ink"), read(null).passes().stream()
				.map(PassValues.Pass::output).toList());
	}

	@Test
	public void pausedItIsTheFrameThatStands() {
		show(sim("#pragma se output format=r32f"), 3);
		engine.setPaused(true);
		frame();
		float[] pixels = write("r32f", completed());
		int draws = device.draws.size();
		assertEquals(Float.floatToRawIntBits(pixels[4]),
				ByteBuffer.wrap(read(null).texels())
						.order(ByteOrder.nativeOrder()).getInt(4));
		assertEquals(draws, device.draws.size());
	}

	@Test
	public void aDeviceThatCannotReadThemBackSaysSo() {
		show(sim("#pragma se output format=rgba16f"), 2);
		device.readsBack = false;
		assertEquals(Said.of(Said.Kind.VALUES_NOT_READ),
				read(null).problem());
	}

	@Test
	public void moreThanAnArrayHoldsSaysSo() {
		device.maxTextureSize = 16384;
		show(sim("#pragma se pass size=16384x16384\n" +
				"#pragma se output format=rgba32f"), 1);
		assertEquals(Said.of(Said.Kind.OUT_OF_MEMORY), read(null).problem());
	}

	@Test
	public void anotherShaderHasNoneOfThese() {
		show(sim("#pragma se output format=rgba16f"), 2);
		for (var other : new String[]{"other.frag", null}) {
			engine.readValues(other, null, values -> assertEquals(
					Said.of(Said.Kind.VALUES_NOT_READ), values.problem()));
		}
	}

	@Test
	public void oddSizesAndASinglePixelKeepEveryBit() throws IOException {
		for (var format : Format.values()) {
			for (int[] size : new int[][]{{1, 1}, {3, 5}, {7, 1}, {1, 9}}) {
				int width = size[0], height = size[1];
				if (format.bits == 8) {
					continue;
				}
				int bytes = format.bits / 8;
				var texels = new byte[width * height * format.channels * bytes];
				new java.util.Random(7).nextBytes(texels);
				var out = new ByteArrayOutputStream();
				Exr.write(out, texels, width, height, format);
				var file = new File(out.toByteArray());
				assertArrayEquals(size, new int[]{file.width, file.height});
				assertEquals(format.whole ? 0 : bytes == 2 ? 1 : 2, file.type);
				var in = ByteBuffer.wrap(texels)
						.order(ByteOrder.LITTLE_ENDIAN);
				for (int y = height; y-- > 0; ) {
					for (int x = 0; x < width; ++x) {
						for (int c = 0; c < format.channels; ++c) {
							assertEquals(bytes == 2 ? in.getShort() & 0xffff
									: in.getInt(), file.at(c, x, y));
						}
						if (format.channels == 2) {
							assertEquals(0, file.at(2, x, y));
						}
					}
				}
			}
		}
	}

	// The list was opened with a float pass; an edit that ran meanwhile made
	// it rgba8. The phone reads floats, so it must not be blamed.
	@Test
	public void aFormatChangedMeanwhileIsNotTheDevicesFault() {
		show(sim("#pragma se output format=rgba16f"), 2);
		assertNull(read(null).problem());
		control("#pragma se output format=rgba8");
		frames(3);
		assertNotEquals(Said.of(Said.Kind.VALUES_NOT_READ),
				read(null).problem());
	}

	// The question which pass is open and the screen gets another size.
	@Test
	public void aPassOfAnotherSizeIsStillTheOneChosen() {
		show(sim("#pragma se output format=rgba16f"), 2);
		var pass = read(null).of();
		engine.onSurfaceChanged(4, 8);
		frames(2);
		var values = read(pass);
		assertNull(values.problem());
		assertEquals(List.of(4, 8), List.of(values.of().width(),
				values.of().height()));
		assertEquals(4 * 8 * 8, values.texels().length);
	}

	// A file as the layout of OpenEXR says, without compression.
	private static final class File {
		private final ByteBuffer in;
		private final List<String> channels = new ArrayList<>();
		private final int table;
		int type;
		int width;
		int height;

		File(byte[] bytes) {
			in = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
			assertEquals(20000630, in.getInt());
			assertEquals(2, in.getInt());
			var sizes = new TreeMap<String, Integer>();
			for (String name; !(name = text()).isEmpty(); ) {
				text();
				sizes.put(name, in.getInt());
				int from = in.position();
				if (name.equals("channels")) {
					for (String channel; !(channel = text()).isEmpty(); ) {
						channels.add(channel);
						type = in.getInt();
						in.position(in.position() + 12);
					}
				} else if (name.equals("dataWindow")) {
					assertEquals(0, in.getLong());
					width = in.getInt() + 1;
					height = in.getInt() + 1;
				}
				in.position(from + sizes.get(name));
			}
			assertEquals(List.of("channels", "compression", "dataWindow",
					"displayWindow", "lineOrder", "pixelAspectRatio",
					"screenWindowCenter", "screenWindowWidth"),
					List.copyOf(sizes.keySet()));
			table = in.position();
			assertEquals(bytes.length, (int) in.getLong(table + 8 *
					(height - 1)) + 8 + width * channels.size() * bytes());
		}

		private int bytes() {
			return type == 1 ? 2 : 4;
		}

		private String text() {
			var text = new StringBuilder();
			for (byte c; (c = in.get()) != 0; ) {
				text.append((char) c);
			}
			return text.toString();
		}

		// y from the top.
		int at(int channel, int x, int y) {
			int line = (int) in.getLong(table + 8 * y);
			assertEquals(y, in.getInt(line));
			int at = line + 8 + (channels.indexOf("RGBA".substring(channel,
					channel + 1)) * width + x) * bytes();
			return bytes() == 2 ? in.getShort(at) & 0xffff : in.getInt(at);
		}
	}
}
