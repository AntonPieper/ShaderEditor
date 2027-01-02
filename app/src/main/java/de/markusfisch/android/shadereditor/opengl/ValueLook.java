package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.HostDirective.Draw;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceText;
import de.markusfisch.android.shadereditor.tree.ValueBytes;
import de.markusfisch.android.shadereditor.tree.ValueProbe;

// GL thread. The value of one name, while it is asked: the shader of its
// pass with one line more (ValueProbe). A vertex shader's goes over
// transform feedback for every vertex, a fragment shader's is drawn into
// a few pixels of whole numbers, one of GLSL ES 1.00 into bytes
// (ValueBytes). It is taken at most once a second, and at
// once for another pixel.
final class ValueLook {
	// As of the look at vertices.
	private static final int MAX_VERTICES = 1 << 18;
	// se_bits and se_kind.
	private static final int STRIDE = 5;
	private static final long PERIOD_NS = 1000000000L;

	@NonNull
	private final GlDevice device;
	@NonNull
	final ValueAsk ask;
	final int pass;
	private final boolean stage;
	// Whether it is a fragment shader of GLSL ES 1.00.
	private final boolean old;
	private final int glesVersion;
	@Nullable
	private final Draw draw;
	// What the engine fills of the pass as it is drawn.
	@NonNull
	private final List<UniformDef> table;
	@Nullable
	private PlanPass program;
	private String expression = "";
	private int records;
	private int buffer;
	@Nullable
	private GlFramebuffer framebuffer;
	// se_bits and se_kind, or the bytes of both.
	@NonNull
	private final List<GlTexture2D> written = new ArrayList<>();
	// The place asked, 0 to 1 from the bottom left, and its pixel in the
	// last capture.
	private final float[] at;
	private int x;
	private int y;
	@Nullable
	private ValueFacts facts;
	private boolean held;
	private boolean unread;
	// Whether the pass was drawn since the last capture.
	private boolean behind;
	// Of the frame being drawn and of the last captured, on the host's clock.
	private long now;
	private long capturedAt;
	private int chosen;

	// The pass that compiles what is asked, and its shader with one line
	// more; probe is null where the name has no value there.
	record Spot(int pass, boolean vertex, @NonNull PlanSource source,
			@Nullable ValueProbe probe) {
		int version() {
			return CompiledSource.version(PreprocessorScan.scan(
					SourceText.lines(vertex ? source.vertex()
							: source.fragment()), null));
		}
	}

	// Null where no pass compiles the line as it was asked.
	@Nullable
	static Spot find(@NonNull RenderPlan plan, int language,
			@NonNull List<Tuning> tunings, @NonNull ValueAsk ask,
			@NonNull PassSchedule schedule) {
		Spot found = null;
		for (int i = 0; i < plan.passes().size(); ++i) {
			var source = schedule.hasTarget(i) ? PlanSource.of(plan.programs()
							.get(plan.passes().get(i).program()), language,
					tunings, null, new ArrayList<>()) : null;
			for (int stage = 0; stage < 2 && source != null; ++stage) {
				var spot = spot(i, stage == 0, source, ask);
				if (spot != null && spot.probe != null &&
						spot.probe.called()) {
					return spot;
				}
				// Of what several passes include, one that has the name
				// and does not get there is better than none.
				found = found == null || found.probe == null && spot != null
						? spot : found;
			}
		}
		return found;
	}

	@Nullable
	private static Spot spot(int pass, boolean vertex,
			@NonNull PlanSource source, @NonNull ValueAsk ask) {
		String text = vertex ? source.vertex() : source.fragment();
		var map = vertex ? source.vertexSourceMap() : source.sourceMap();
		int start = 0;
		for (var line : map != null ? map.lines()
				: List.<SourceLocation>of()) {
			if (!line.isGenerated() && line.file().equals(ask.file()) &&
					line.line() == ask.line() + 1) {
				if (!text.startsWith(ask.before() + ask.name(), start)) {
					return null;
				}
				return new Spot(pass, vertex, source, probe(text,
						start + ask.before().length(), vertex));
			}
			start = text.indexOf('\n', start) + 1;
			if (start == 0) {
				break;
			}
		}
		return null;
	}

	@Nullable
	private static ValueProbe probe(@NonNull String text, int offset,
			boolean vertex) {
		var scan = PreprocessorScan.scan(SourceText.lines(text), null);
		boolean old = CompiledSource.version(scan) < 300;
		int head = 0;
		for (var directive : scan.directives()) {
			if (directive.kind() == PreprocessorScan.Kind.VERSION) {
				head = directive.end();
				break;
			}
		}
		return ValueProbe.of(text, offset, vertex, old,
				scan.behindExtensions(head));
	}

	// at: where the pixel lies in a fragment shader's picture.
	ValueLook(@NonNull GlDevice device, @NonNull RenderPlan plan,
			@NonNull Spot spot, @NonNull List<UniformDef> table,
			int glesVersion, @NonNull ValueAsk ask,
			@NonNull List<Tuning> tunings, @NonNull float[] at, int chosen) {
		this.device = device;
		this.ask = ask;
		this.at = at;
		this.chosen = chosen;
		pass = spot.pass;
		this.table = table;
		stage = spot.vertex;
		old = !stage && spot.version() < 300;
		this.glesVersion = glesVersion;
		draw = plan.passes().get(pass).draw();
		if (spot.probe == null || !(stage ? linkVertex(plan, spot)
				: linkFragment(plan, spot))) {
			release();
			facts = ValueFacts.none(ask);
			unread = true;
			return;
		}
		expression = spot.probe.expression();
		program.applyTuning(tunings);
	}

	private boolean linkVertex(RenderPlan plan, Spot spot) {
		var source = spot.source;
		var linked = device.createCaptureProgram(spot.probe.text(),
				source.vertexSourceMap(),
				"#version " + spot.version() + " es\nvoid main() {}\n",
				new String[]{"se_bits", "se_kind"}).getProgram();
		if (linked == null) {
			return false;
		}
		program = PlanPass.capture(device, plan, pass, table, linked,
				source);
		if (program.createSamplers() != null) {
			return false;
		}
		records = draw == null ? 0 : (int) Math.min((long) draw.vertices() *
				draw.copies(), MAX_VERTICES);
		if (records > draw.vertices()) {
			records -= records % draw.vertices();
		}
		device.clearErrors();
		buffer = device.createBuffer(records * STRIDE * 4, null);
		return records > 0 && device.takeError("glBufferData") == null;
	}

	private boolean linkFragment(RenderPlan plan, Spot spot) {
		var source = spot.source;
		var linked = device.createProgram(source.vertex(),
				source.vertexSourceMap(), spot.probe.text(),
				source.sourceMap())
				.getProgram();
		if (linked == null) {
			return false;
		}
		program = PlanPass.capture(device, plan, pass, table, linked,
				source);
		if (glesVersion >= 3 && program.createSamplers() != null) {
			return false;
		}
		framebuffer = device.createFramebuffer();
		if (old) {
			written.add(device.createTexture2D());
			device.allocateTexture2D(written.get(0), ValueBytes.WIDTH, 2);
		} else {
			written.add(device.createWholeTexture());
			written.add(device.createWholeTexture());
		}
		for (int i = 0; i < written.size(); ++i) {
			if (device.attachColor(framebuffer, written.get(i), i, 0) !=
					null) {
				return false;
			}
		}
		if (!old) {
			device.drawBuffers(framebuffer, 3);
		}
		device.bindFramebuffer(null);
		return true;
	}

	void applyTuning(@NonNull List<Tuning> tunings) {
		if (program != null) {
			program.applyTuning(tunings);
		}
	}

	void choose(int vertex) {
		if (stage && vertex != chosen) {
			chosen = vertex;
			unread = held;
		}
	}

	// Before a frame at now.
	void begin(long now) {
		this.now = now;
	}

	// Asks for another pixel; true where it has to be drawn for it.
	boolean move(@NonNull float[] to) {
		if (stage || program == null || Arrays.equals(at, to)) {
			return false;
		}
		at[0] = to[0];
		at[1] = to[1];
		held = false;
		return true;
	}

	// Whether there is nothing left to capture for a first value.
	boolean isHeld() {
		return held || program == null;
	}

	// Whether the pass drew a picture whose value was not taken.
	boolean isBehind() {
		return behind;
	}

	// Whether the next picture is captured, however fresh it is.
	boolean isDue() {
		return !held || now - capturedAt >= PERIOD_NS;
	}

	// As VertexLook.capture(), of the pass's finest level with its width
	// and height. fresh: whatever the time of the last.
	void capture(@NonNull ActiveBuiltins builtins, @NonNull FrameInputs frame,
			@NonNull Map<PlanBindings.Texture, GlTexture> textures,
			@Nullable CameraSource.Binding camera,
			@NonNull Map<String, SoundTexture> sounds,
			@NonNull PlanPass.Outputs outputs,
			@NonNull FullScreenQuad quad, int width, int height,
			boolean fresh) {
		behind = program != null && !fresh && !isDue();
		if (program == null || behind) {
			return;
		}
		capturedAt = now;
		if (!builtins.write(frame, device, program)) {
			// The compiler dropped from the pass what this name is made of,
			// so nothing provides it.
			release();
			facts = ValueFacts.none(ask);
			unread = true;
			return;
		}
		program.bind(textures, camera, sounds, outputs);
		if (stage) {
			device.capture(buffer, Math.min(records, draw.vertices()),
					Math.max(1, records / draw.vertices()));
		} else {
			x = Math.min(width - 1, (int) (at[0] * width));
			y = Math.min(height - 1, (int) (at[1] * height));
			var bound = device.boundTarget();
			device.bindFramebuffer(framebuffer);
			// At its place among the 2 x 2 pixels the GPU works out as one,
			// for the derivatives.
			program.setPixel(x & ~1, y & ~1, old);
			if (old) {
				drawBytes(quad);
			} else {
				device.setViewport(-(x & ~1), -(y & ~1), width, height);
				device.clearWhole(0);
				device.clearWhole(1);
				if (draw != null) {
					device.drawArrays(GlDevice.glMode(draw.mode()),
							draw.vertices(), draw.copies());
				} else {
					device.draw(quad);
				}
			}
			device.restoreTarget(bound);
		}
		program.unbind();
		held = unread = true;
	}

	// A shader of GLSL ES 1.00 has no vertex shader of its own, so nothing
	// but gl_FragCoord tells it where it is.
	private void drawBytes(@NonNull FullScreenQuad quad) {
		// It may move a byte by one.
		boolean dither = device.isEnabled(GLES20.GL_DITHER);
		if (dither) {
			device.disable(GLES20.GL_DITHER);
		}
		device.setViewport(0, 0, ValueBytes.WIDTH, 2);
		device.clear(GLES20.GL_COLOR_BUFFER_BIT);
		device.draw(quad);
		if (dither) {
			device.enable(GLES20.GL_DITHER);
		}
	}

	// What there is to tell, or null for nothing new.
	@Nullable
	ValueFacts facts() {
		if (!unread) {
			return null;
		}
		unread = false;
		if (program != null) {
			facts = stage ? readVertices() : readPixel();
		}
		return facts;
	}

	@Nullable
	private ValueFacts readVertices() {
		int size = records * STRIDE * 4;
		int copy = device.copyBuffer(buffer, size);
		var bytes = device.mapBuffer(copy, size);
		ValueFacts read = facts;
		if (bytes != null) {
			bytes.order(ByteOrder.nativeOrder());
			read = vertices(bytes, records, draw, chosen, ask, expression);
			device.unmapBuffer(copy);
		}
		device.deleteReadBuffer(copy);
		return read;
	}

	@NonNull
	static ValueFacts vertices(@NonNull ByteBuffer data, int records,
			@NonNull Draw draw, int chosen, @NonNull ValueAsk ask,
			@NonNull String expression) {
		int at = chosen >= 0 && chosen < records ? chosen : 0;
		long all = (long) draw.vertices() * draw.copies();
		int code = 0;
		for (int i = 0; i < records && code == 0; ++i) {
			code = data.getInt(i * STRIDE * 4 + 16);
		}
		int n = draw.vertices();
		int instance = draw.copies() > 1 ? at / n : -1;
		if (code == 0) {
			return new ValueFacts(ask, ValueFacts.Status.NOT_REACHED,
					expression, ValueProbe.FLOAT, null, null, null, 0, true,
					at % n, instance, 0, records, all);
		}
		int kind = ValueProbe.kind(code), size = ValueProbe.size(code);
		var low = new double[size];
		var high = new double[size];
		for (int k = 0; k < size; ++k) {
			low[k] = high[k] = Double.NaN;
		}
		int nan = 0;
		double[] value = null;
		for (int i = 0; i < records; ++i) {
			int from = i * STRIDE * 4;
			if (data.getInt(from + 16) == 0) {
				continue;
			}
			boolean bad = false;
			var here = i == at ? new double[size] : null;
			for (int k = 0; k < size; ++k) {
				double v = ValueFacts.decode(kind, data.getInt(from + k * 4));
				if (here != null) {
					here[k] = v;
				}
				if (Double.isNaN(v) || Double.isInfinite(v)) {
					bad = true;
					continue;
				}
				low[k] = Double.isNaN(low[k]) ? v : Math.min(low[k], v);
				high[k] = Double.isNaN(high[k]) ? v : Math.max(high[k], v);
			}
			if (here != null) {
				value = here;
			}
			if (bad) {
				++nan;
			}
		}
		return new ValueFacts(ask, value != null ? ValueFacts.Status.VALUE
				: ValueFacts.Status.NOT_REACHED, expression, kind, value, low,
				high, nan, true, at % n, instance,
				ValueProbe.times(data.getInt(at * STRIDE * 4 + 16)), records,
				all);
	}

	@NonNull
	private ValueFacts readPixel() {
		var read = IntBuffer.allocate(4);
		var bound = device.boundTarget();
		int code;
		device.bindFramebuffer(framebuffer);
		if (old) {
			// Red is the lowest byte of a number.
			var row = IntBuffer.allocate(ValueBytes.WIDTH);
			device.readPixels(0, y & 1, ValueBytes.WIDTH, 1, row);
			for (int i = 0; i < 4; ++i) {
				read.put(i, row.get(2 * i + (x & 1)));
			}
			code = row.get(2 * ValueBytes.KIND + (x & 1));
			// A discarded pixel has the color it was cleared to.
			code = ValueProbe.size(code) > 0 ? code : 0;
		} else {
			var kinds = IntBuffer.allocate(4);
			device.readWhole(0, x & 1, y & 1, read);
			device.readWhole(1, x & 1, y & 1, kinds);
			code = kinds.get(0);
		}
		device.restoreTarget(bound);
		int kind = ValueProbe.kind(code);
		int size = ValueProbe.size(code);
		double[] value = null;
		if (size > 0) {
			value = new double[size];
			for (int k = 0; k < size; ++k) {
				value[k] = ValueFacts.decode(kind, read.get(k));
			}
		}
		return new ValueFacts(ask, size > 0 ? ValueFacts.Status.VALUE
				: ValueFacts.Status.NOT_REACHED, expression, kind, value,
				null, null, 0, false, x, y, ValueProbe.times(code), 0, 0);
	}

	void release() {
		if (program != null) {
			program.release();
			program = null;
		}
		if (buffer != 0) {
			device.deleteBuffer(buffer);
			buffer = 0;
		}
		device.deleteFramebuffer(framebuffer);
		framebuffer = null;
		for (var texture : written) {
			device.deleteTexture(texture);
		}
		written.clear();
		held = false;
	}

	// After the context was lost with its objects.
	void discard() {
		if (program != null) {
			program.discard();
		}
	}
}
