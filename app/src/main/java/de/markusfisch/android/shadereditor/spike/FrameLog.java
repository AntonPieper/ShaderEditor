package de.markusfisch.android.shadereditor.spike;

import android.app.Activity;
import android.os.Build;
import android.os.Handler;
import android.view.FrameMetrics;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

// Every frame of the window and of the shader during a gesture. One line per
// frame in files/spike/<label>.csv, one per gesture in summary.csv.
final class FrameLog {
	private final Activity activity;
	private final StringBuilder raw = new StringBuilder();
	private final StringBuilder summary = new StringBuilder();
	// Guarded by this: {vsync, total, ui, deadline or 0}, ns.
	private final List<long[]> window = new ArrayList<>();
	private final List<Long> gl = new ArrayList<>();
	private boolean on;
	private String gesture;
	private int layouts;
	private int dropped;
	private long still;

	FrameLog(Activity activity, Handler handler) {
		this.activity = activity;
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
			return;
		}
		activity.getWindow().addOnFrameMetricsAvailableListener(
				(w, m, missed) -> {
					long ui = m.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) +
							m.getMetric(FrameMetrics.ANIMATION_DURATION) +
							m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) +
							m.getMetric(FrameMetrics.DRAW_DURATION);
					long deadline = Build.VERSION.SDK_INT >= 31
							? m.getMetric(FrameMetrics.DEADLINE) : 0;
					synchronized (this) {
						if (on) {
							dropped += missed;
							window.add(new long[]{m.getMetric(
									FrameMetrics.INTENDED_VSYNC_TIMESTAMP),
									m.getMetric(FrameMetrics.TOTAL_DURATION),
									ui, deadline});
						}
					}
				}, handler);
	}

	synchronized void still(long nanos) {
		still = nanos;
	}

	synchronized void gl(long now) {
		if (on) {
			gl.add(now);
		}
	}

	synchronized void start(String gesture, int layouts) {
		this.gesture = gesture;
		this.layouts = layouts;
		window.clear();
		gl.clear();
		dropped = 0;
		still = 0;
		on = true;
	}

	synchronized void end(int layoutsNow, boolean open) {
		on = false;
		double[] total = new double[window.size()];
		double[] ui = new double[window.size()];
		int late = 0;
		// Display frames without a new frame of the window: what the eye
		// sees as a jerk.
		int skipped = 0;
		double hz = activity.getWindowManager().getDefaultDisplay()
				.getRefreshRate();
		for (int i = 0; i < total.length; ++i) {
			long[] f = window.get(i);
			total[i] = f[1] / 1e6;
			ui[i] = f[2] / 1e6;
			late += f[1] > (f[3] > 0 ? f[3] : 1e9 / hz) ? 1 : 0;
			long gap = i > 0 ? f[0] - window.get(i - 1)[0] : 0;
			skipped += (int) Math.max(0, Math.round(gap * hz / 1e9) - 1);
			raw.append(String.format(Locale.ROOT, "%s,window,%d,%.2f,%.2f\n",
					gesture, f[0], total[i], ui[i]));
		}
		double[] gaps = new double[Math.max(0, gl.size() - 1)];
		for (int i = 0; i < gaps.length; ++i) {
			gaps[i] = (gl.get(i + 1) - gl.get(i)) / 1e6;
			raw.append(String.format(Locale.ROOT, "%s,gl,%d,%.2f,\n",
					gesture, gl.get(i + 1), gaps[i]));
		}
		Arrays.sort(total);
		Arrays.sort(ui);
		Arrays.sort(gaps);
		summary.append(String.format(Locale.ROOT,
				"%%s,%s,%s,%d,%.1f,%.1f,%.1f,%.1f,%d,%d,%d,%d,%d,%.1f,%.1f,%.1f\n",
				gesture, open ? "open" : "shut", total.length, at(total, .5),
				at(total, .9), at(total, 1), at(ui, .9), late, skipped,
				layoutsNow - layouts, dropped, gl.size(), at(gaps, .5),
				at(gaps, 1), still / 1e6));
	}

	private static double at(double[] sorted, double part) {
		return sorted.length == 0 ? 0
				: sorted[(int) Math.round((sorted.length - 1) * part)];
	}

	synchronized void write(String label) {
		File folder = new File(activity.getFilesDir(), "spike");
		//noinspection ResultOfMethodCallIgnored
		folder.mkdirs();
		File all = new File(folder, "summary.csv");
		boolean first = !all.exists();
		try (var out = new FileWriter(all, true);
				var each = new FileWriter(new File(folder, label + ".csv"))) {
			if (first) {
				out.write("label,gesture,ends,frames,p50,p90,max,ui90,late," +
						"skipped,layouts,unreported,glframes,gl50,glmax," +
						"still\n");
			}
			out.write(summary.toString().replace("%s", label));
			each.write(raw.toString());
		} catch (IOException e) {
			SheetSpike.log("cannot write: " + e);
		}
		summary.setLength(0);
		raw.setLength(0);
	}
}
