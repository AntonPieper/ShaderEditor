package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.HostDirective.Draw;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;
import de.markusfisch.android.shadereditor.project.SourceText;
import de.markusfisch.android.shadereditor.project.ValueProbe;

// GL thread. The value of one name, while it is asked: the shader of its
// pass with one line more (ValueProbe). A vertex shader's goes over
// transform feedback for every vertex, a fragment shader's is drawn into
// one pixel of whole numbers. It is taken at most once a second.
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
	@Nullable
	private final Draw draw;
	@Nullable
	private PlanPass program;
	private String expression = "";
	private int records;
	private int buffer;
	@Nullable
	private GlFramebuffer framebuffer;
	@Nullable
	private GlTexture2D bits;
	@Nullable
	private GlTexture2D kinds;
	// Of the pixel asked, 0 to 1 from the bottom left, and the pixel of
	// the last capture.
	private final float[] at;
	private int x;
	private int y;
	@Nullable
	private ValueFacts facts;
	private boolean held;
	private boolean unread;
	private long capturedAt;
	private int chosen;

	// Where the file and line are compiled by a pass of the plan; null for
	// no such place.
	record Spot(int pass, boolean vertex, @NonNull PlanSource source,
			int offset) {
	}

	@Nullable
	static Spot find(@NonNull RenderPlan plan, int language,
			@NonNull List<Tuning> tunings, @NonNull ValueAsk ask,
			@NonNull PassSchedule schedule) {
		// The pass whose own file it is, before one that includes it.
		for (int own = 1; own >= 0; --own) {
			for (int i = 0; i < plan.passes().size(); ++i) {
				var program = plan.programs()
						.get(plan.passes().get(i).program());
				var vertex = program.vertex();
				boolean isVertex = vertex != null &&
						vertex.file().equals(ask.file());
				if (!schedule.hasTarget(i) || own == 1 && !isVertex &&
						!program.file().equals(ask.file())) {
					continue;
				}
				var source = PlanSource.of(program, language, tunings, null,
						new ArrayList<>());
				if (source == null) {
					continue;
				}
				if (vertex != null) {
					int offset = offset(source.vertex(),
							source.vertexSourceMap(), ask);
					if (offset >= 0) {
						return new Spot(i, true, source, offset);
					}
				}
				int offset = offset(source.fragment(), source.sourceMap(),
						ask);
				if (offset >= 0) {
					return new Spot(i, false, source, offset);
				}
			}
		}
		return null;
	}

	private static int offset(String text, @Nullable SourceMap map,
			ValueAsk ask) {
		if (map == null) {
			return -1;
		}
		int start = 0;
		for (SourceLocation line : map.lines()) {
			int end = text.indexOf('\n', start);
			end = end < 0 ? text.length() : end;
			if (!line.isGenerated() && line.file().equals(ask.file()) &&
					line.line() == ask.line() + 1) {
				return Math.min(start + ask.column(), end);
			}
			if (end == text.length()) {
				break;
			}
			start = end + 1;
		}
		return -1;
	}

	// at: where the pixel lies in a fragment shader's picture.
	ValueLook(@NonNull GlDevice device, @NonNull RenderPlan plan,
			@NonNull Spot spot, @NonNull ValueAsk ask,
			@NonNull List<Tuning> tunings, @NonNull float[] at, int chosen) {
		this.device = device;
		this.ask = ask;
		this.at = at;
		this.chosen = chosen;
		pass = spot.pass;
		stage = spot.vertex;
		draw = plan.passes().get(pass).draw();
		var source = spot.source;
		var probe = ValueProbe.of(stage ? source.vertex() : source.fragment(),
				spot.offset, stage);
		if (probe == null || !(stage ? linkVertex(plan, source, probe)
				: linkFragment(plan, source, probe))) {
			release();
			facts = ValueFacts.none(ask, CompiledSource.version(
					PreprocessorScan.scan(SourceText.lines(stage
							? source.vertex() : source.fragment()), null)) < 300
					? ValueFacts.Status.OLD : ValueFacts.Status.NONE);
			unread = true;
			return;
		}
		expression = probe.expression();
		program.applyTuning(tunings);
	}

	private boolean linkVertex(RenderPlan plan, PlanSource source,
			ValueProbe.Probe probe) {
		var linked = device.createCaptureProgram(probe.text(),
				source.vertexSourceMap(),
				"#version 300 es\nvoid main() {}\n",
				new String[]{"se_bits", "se_kind"}).getProgram();
		if (linked == null) {
			return false;
		}
		program = PlanPass.capture(device, plan, pass, linked, source);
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

	private boolean linkFragment(RenderPlan plan, PlanSource source,
			ValueProbe.Probe probe) {
		var linked = device.createProgram(source.vertex(),
				source.vertexSourceMap(), probe.text(), source.sourceMap())
				.getProgram();
		if (linked == null) {
			return false;
		}
		program = PlanPass.capture(device, plan, pass, linked, source);
		if (program.createSamplers() != null) {
			return false;
		}
		framebuffer = device.createFramebuffer();
		bits = device.createWholeTexture();
		kinds = device.createWholeTexture();
		if (device.attachColor(framebuffer, bits, 0, 0) != null ||
				device.attachColor(framebuffer, kinds, 1, 0) != null) {
			return false;
		}
		device.drawBuffers(framebuffer, 3);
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

	// Whether there is nothing left to capture for a first value.
	boolean isHeld() {
		return held || program == null;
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
		long now = System.nanoTime();
		if (program == null || held && !fresh && now - capturedAt < PERIOD_NS) {
			return;
		}
		capturedAt = now;
		builtins.write(frame, device, program);
		program.bind(textures, camera, sounds, outputs);
		if (stage) {
			device.capture(buffer, Math.min(records, draw.vertices()),
					Math.max(1, records / draw.vertices()));
		} else {
			x = Math.min(width - 1, (int) (at[0] * width));
			y = Math.min(height - 1, (int) (at[1] * height));
			var bound = device.boundTarget();
			device.bindFramebuffer(framebuffer);
			device.setViewport(-x, -y, width, height);
			device.clearWhole(0);
			device.clearWhole(1);
			program.setPixel(x, y);
			if (draw != null) {
				device.drawArrays(GlDevice.glMode(draw.mode()),
						draw.vertices(), draw.copies());
			} else {
				device.draw(quad);
			}
			device.restoreTarget(bound);
		}
		program.unbind();
		held = unread = true;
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
		int at = Math.max(0, Math.min(chosen, records - 1));
		int code = 0;
		for (int i = 0; i < records && code == 0; ++i) {
			code = data.getInt(i * STRIDE * 4 + 16);
		}
		int n = draw.vertices();
		int instance = draw.copies() > 1 ? at / n : -1;
		if (code == 0) {
			return new ValueFacts(ask, ValueFacts.Status.NOT_REACHED,
					expression, ValueProbe.FLOAT, null, null, null, 0, true,
					at % n, instance);
		}
		int kind = code >> 4, size = code & 15;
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
				high, nan, true, at % n, instance);
	}

	@NonNull
	private ValueFacts readPixel() {
		var read = IntBuffer.allocate(4);
		var code = IntBuffer.allocate(4);
		var bound = device.boundTarget();
		device.bindFramebuffer(framebuffer);
		device.readWhole(0, read);
		device.readWhole(1, code);
		device.restoreTarget(bound);
		int kind = code.get(0) >> 4, size = code.get(0) & 15;
		double[] value = null;
		if (size > 0) {
			value = new double[size];
			for (int k = 0; k < size; ++k) {
				value[k] = ValueFacts.decode(kind, read.get(k));
			}
		}
		return new ValueFacts(ask, size > 0 ? ValueFacts.Status.VALUE
				: ValueFacts.Status.NOT_REACHED, expression, kind, value,
				null, null, 0, false, x, y);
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
		device.deleteTexture(bits);
		device.deleteTexture(kinds);
		bits = kinds = null;
		held = false;
	}

	// After the context was lost with its objects.
	void discard() {
		if (program != null) {
			program.discard();
		}
	}
}
