package de.markusfisch.android.shadereditor.probe;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.GLES30;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Times a case in turns with a reference picture: reference, case,
 * reference, case, reference. Every batch is a number of draws closed by a
 * finish, timed by the wall clock and, where there is one, the GPU's timer.
 */
final class LabRunner implements AutoCloseable {
	private static final int TIME_ELAPSED = 0x88BF;
	private static final int GPU_DISJOINT = 0x8FBB;
	private static final double BATCH_MS = 40;
	private static final int ROUNDS = 7;

	private final Context context;
	private final LabReport report;
	private final boolean timer;
	private final Map<String, JSONObject> specs = new HashMap<>();
	private final LabCase ref;
	private final int refCount;
	private final String refDrawn;
	private final int[] query = new int[1];
	private final long started;
	private double oneMs;

	LabRunner(Context context, LabReport report, JSONArray cases,
			long started) throws IOException, JSONException {
		this.context = context;
		this.report = report;
		this.started = started;
		for (int i = 0; i < cases.length(); ++i) {
			JSONObject spec = cases.getJSONObject(i);
			specs.put(spec.getString("id"), spec);
		}
		timer = LabGl.extension("GL_EXT_disjoint_timer_query");
		if (timer) {
			GLES30.glGenQueries(1, query, 0);
		}
		ref = open("ref");
		refCount = calibrate(ref);
		refDrawn = drawRef();
	}

	/** Cases this run leaves out, wherever they would be drawn. */
	List<String> skip = List.of();

	LabCase open(String id) throws IOException, JSONException {
		if (skip.contains(id)) {
			throw new IllegalStateException("skipped");
		}
		LabCase c = new LabCase(specs.get(id));
		try {
			c.load(context.getAssets());
		} catch (Throwable e) {
			c.close();
			throw e;
		}
		return c;
	}

	/**
	 * Whether the reference picture is no longer what this phone drew at
	 * first. After a GPU reset the context takes every call and draws
	 * nothing, so all that follows would be timed at zero.
	 */
	boolean lost() {
		try {
			return !drawRef().equals(refDrawn);
		} catch (IOException | JSONException | RuntimeException e) {
			return true;
		}
	}

	private String drawRef() throws IOException, JSONException {
		ref.draw();
		ref.finish();
		StringBuilder crcs = new StringBuilder();
		ref.compare(context.getAssets(), ref.read(), crcs, new long[1]);
		return crcs.toString();
	}

	double seconds() {
		return (SystemClock.elapsedRealtime() - started) * 1e-3;
	}

	/** A case's line: what it takes, against the reference, and its pixels. */
	void measure(String id, String pass) {
		List<Object> line = new ArrayList<>(Arrays.asList(
				"id", id, "pass", pass, "t", round(seconds())));
		try (LabCase c = open(id)) {
			line.add("group");
			line.add(c.group);
			line.add("compile");
			line.add(round(c.compileMs));
			line.add("link");
			line.add(round(c.linkMs));

			long start = System.nanoTime();
			c.draw();
			c.finish();
			line.add("first");
			line.add(round((System.nanoTime() - start) * 1e-6));
			StringBuilder crcs = new StringBuilder();
			long[] diff = {0};
			c.compare(context.getAssets(), c.read(), crcs, diff);
			line.add("crc");
			line.add(crcs.toString());
			line.add("diff");
			line.add(diff[0]);

			int n = calibrate(c);
			int rounds = oneMs > 100 ? 3 : ROUNDS;
			double[] ms = new double[rounds];
			double[] rel = new double[rounds];
			double[] gpu = new double[rounds];
			double[] gpuRel = new double[rounds];
			double[] refs = new double[rounds + 1];
			int bad = 0;
			double[] before = batch(ref, refCount);
			refs[0] = before[0];
			for (int r = 0; r < rounds; ++r) {
				double[] x = batch(c, n);
				double[] after = batch(ref, refCount);
				refs[r + 1] = after[0];
				ms[r] = x[0];
				rel[r] = 2 * x[0] / (before[0] + after[0]);
				gpu[r] = x[1];
				double near = (before[1] + after[1]) / 2;
				gpuRel[r] = x[1] > 0 && before[1] > 0 && after[1] > 0
						? x[1] / near : -1;
				if (x[1] <= 0) {
					++bad;
				}
				before = after;
			}
			line.add("n");
			line.add(n);
			line.add("ms");
			line.add(spread(ms));
			line.add("rel");
			line.add(spread(rel));
			line.add("ref");
			line.add(spread(refs));
			if (timer) {
				line.add("gpu");
				line.add(spread(gpu));
				line.add("gpuRel");
				line.add(spread(gpuRel));
				line.add("gpuBad");
				line.add(bad);
			}
			int error = GLES20.glGetError();
			if (error != 0) {
				line.add("glError");
				line.add(error);
			}
		} catch (Throwable e) {
			line.add("error");
			line.add(String.valueOf(e.getMessage() != null
					? e.getMessage() : e.toString()));
		}
		line.add("thermal");
		line.add(thermal());
		report.line("case", line.toArray());
	}

	/** Ms of one draw, about, after a warm-up draw. */
	private int calibrate(LabCase c) {
		c.draw();
		c.finish();
		double one = Math.max(.05, batch(c, 2)[0]);
		oneMs = one;
		return (int) Math.max(1, Math.min(200, Math.round(BATCH_MS / one)));
	}

	/** {wall ms, gpu ms} of one of n draws; gpu -1 where there is none. */
	double[] batch(LabCase c, int n) {
		int[] disjoint = new int[1];
		if (timer) {
			GLES20.glGetIntegerv(GPU_DISJOINT, disjoint, 0);
			GLES30.glBeginQuery(TIME_ELAPSED, query[0]);
		}
		long start = System.nanoTime();
		for (int i = 0; i < n; ++i) {
			c.draw();
		}
		if (timer) {
			GLES30.glEndQuery(TIME_ELAPSED);
		}
		c.finish();
		double wall = (System.nanoTime() - start) * 1e-6 / n;
		double gpu = -1;
		if (timer) {
			int[] ns = new int[1];
			GLES30.glGetQueryObjectuiv(query[0], GLES30.GL_QUERY_RESULT, ns, 0);
			GLES20.glGetIntegerv(GPU_DISJOINT, disjoint, 0);
			if (disjoint[0] == 0) {
				gpu = (ns[0] & 0xffffffffL) * 1e-6 / n;
			}
		}
		return new double[]{wall, gpu};
	}

	/**
	 * Keeps the GPU busy with real passes until the lab is that old, a line
	 * of the reference and each pass every round.
	 */
	void load(double untilSeconds, String... ids) {
		List<LabCase> cases = new ArrayList<>();
		List<Integer> counts = new ArrayList<>();
		for (String id : ids) {
			try {
				LabCase c = open(id);
				cases.add(c);
				counts.add(calibrate(c));
			} catch (Throwable e) {
				report.line("error", "id", id, "error", e.toString());
			}
		}
		while (seconds() < untilSeconds) {
			// Five rounds a line: 600 lines of ten minutes say no more.
			JSONObject line = new JSONObject();
			double[] sums = new double[cases.size()];
			double refSum = 0;
			double refGpu = 0;
			for (int k = 0; k < 5; ++k) {
				double[] r = batch(ref, refCount);
				refSum += r[0];
				refGpu += r[1];
				for (int i = 0; i < cases.size(); ++i) {
					sums[i] += batch(cases.get(i), counts.get(i))[0];
				}
			}
			try {
				line.put("kind", "load");
				line.put("t", round(seconds()));
				line.put("ref", round(refSum / 5));
				line.put("refGpu", round(refGpu / 5));
				for (int i = 0; i < cases.size(); ++i) {
					line.put(cases.get(i).id, round(sums[i] / 5));
				}
				line.put("thermal", thermal());
			} catch (JSONException e) {
				throw new IllegalStateException(e);
			}
			report.line(line);
			beat.run();
			if (lost()) {
				break;
			}
		}
		for (LabCase c : cases) {
			c.close();
		}
	}

	/** Called whenever a line was written inside a long step. */
	Runnable beat = () -> {
	};

	private Object thermal() {
		if (Build.VERSION.SDK_INT < 29) {
			return -1;
		}
		return context.getSystemService(PowerManager.class)
				.getCurrentThermalStatus();
	}

	static double round(double v) {
		return Math.round(v * 1000) / 1000.0;
	}

	/** Lower quartile, median and upper quartile. */
	static JSONArray spread(double[] values) throws JSONException {
		double[] s = values.clone();
		Arrays.sort(s);
		return new JSONArray().put(round(s[s.length / 4]))
				.put(round(s[s.length / 2]))
				.put(round(s[(s.length - 1) - s.length / 4]));
	}

	@Override
	public void close() {
		ref.close();
	}
}
