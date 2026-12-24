package de.markusfisch.android.shadereditor.probe;

import android.app.Service;
import android.content.Intent;
import android.opengl.GLES20;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Runs the lab's steps from the one it is told, in a process of its own, so
 * that a driver that crashes costs one step: the activity starts a new
 * process at the next one.
 */
public class LabService extends Service {
	static final int BEGIN = 1;
	static final int BEAT = 2;
	static final int RESTART = 3;
	static final int DONE = 4;

	// Past this, a device's remaining cases are left out.
	private static final double CASES_END = 1500;
	// Test Lab ends a run at 45 minutes; the load's two halves end by this.
	private static final double LOAD_END = 2520;
	// PowerVR GE8320, 70 times slower than the fastest: only what says
	// whether it compiles, and the price of a draw.
	private static final String SLOW = "a03su";
	private static final List<String> SLOW_GROUPS =
			List.of("forms", "chain");

	private Messenger back;

	@Override
	public IBinder onBind(Intent intent) {
		HandlerThread thread = new HandlerThread(LabReport.TAG);
		thread.start();
		return new Messenger(new Handler(thread.getLooper(), this::run))
				.getBinder();
	}

	private void send(int what, int step) {
		try {
			Message message = Message.obtain(null, what, step, Process.myPid());
			back.send(message);
		} catch (RemoteException e) {
			Log.e(LabReport.TAG, "activity gone", e);
		}
	}

	private interface Step {
		void run(LabRunner runner) throws Exception;
	}

	private record Named(String name, Step step) {
	}

	// The cases in the order of what they decide, then the load, which would
	// spoil the timings of whatever came after it.
	private static List<Named> steps(JSONArray cases, LabReport report,
			LabService service, int[] at, String nonce, int load,
			String[] projects) throws JSONException {
		List<Named> steps = new ArrayList<>();
		Runnable beat = () -> service.send(BEAT, at[0]);
		boolean slow = Build.DEVICE.equals(SLOW);
		addCases(steps, cases, slow, "forms");
		steps.add(new Named("engine builds", r ->
				new LabEngine(service, report, beat, nonce, projects).builds()));
		addCases(steps, cases, slow, "mask", "chain", "frame", "split",
				"meet64", "built", "apart", "home", "force", "compute", "alive", "bits",
				"empty", "particles", "meet", "passes");
		if (load > 0 && !slow) {
			int[] draws = {0};
			for (boolean paced : new boolean[]{true, false}) {
				steps.add(new Named(paced ? "load paced" : "load unpaced",
						r -> {
							r.beat = beat;
							// The same work in both, also after a restart.
							if (draws[0] == 0) {
								draws[0] = r.loadDraws();
							}
							double left = LOAD_END - r.seconds();
							r.load(paced, Math.min(load,
									paced ? left / 2 : left), draws[0]);
						}));
			}
		}
		return steps;
	}

	private static void addCases(List<Named> steps, JSONArray cases,
			boolean slow, String... groups) throws JSONException {
		for (String group : groups) {
			if (slow && !SLOW_GROUPS.contains(group)) {
				continue;
			}
			for (int i = 0; i < cases.length(); ++i) {
				JSONObject c = cases.getJSONObject(i);
				if (!c.getString("group").equals(group)) {
					continue;
				}
				String id = c.getString("id");
				steps.add(new Named(id, r -> {
					if (r.seconds() > CASES_END) {
						throw new IllegalStateException("out of time");
					}
					r.measure(id, "cold");
				}));
			}
		}
	}

	private boolean run(Message message) {
		back = message.replyTo;
		int from = message.arg1;
		long started = message.getData().getLong("started");
		String nonce = message.getData().getString("nonce");
		int load = message.getData().getInt("load");
		String given = message.getData().getString("skip");
		List<String> skip = given == null ? List.of()
				: Arrays.asList(given.split(","));
		String named = message.getData().getString("projects");
		String[] projects = (named != null ? named : "Smoke,Tinderbox")
				.split(",");
		LabReport report = new LabReport(getFilesDir());
		int[] at = {from};
		try {
			JSONArray cases = new JSONArray(LabCase.text(getAssets(),
					"lab/cases.json"));
			List<Named> steps = steps(cases, report, this, at, nonce, load,
					projects);
			LabRunner runner = null;
			LabGl gl = null;
			for (int i = from; i < steps.size(); ++i) {
				at[0] = i;
				send(BEGIN, i);
				Named step = steps.get(i);
				report.line("begin", "step", i, "name", step.name());
				boolean engine = step.name().equals("engine builds");
				try {
					if (engine) {
						// They make contexts of their own.
						step.step().run(null);
						if (gl != null) {
							gl.current();
						}
					} else {
						if (gl == null) {
							gl = new LabGl(null);
							context(report);
							runner = new LabRunner(this, report, cases,
									started);
							runner.skip = skip;
						}
						step.step().run(runner);
					}
				} catch (Throwable e) {
					Log.e(LabReport.TAG, "step failed", e);
					report.line("error", "step", i, "name", step.name(),
							"error", e.toString());
				}
				if (!engine && runner != null && runner.lost()) {
					// This step's numbers are worth nothing; a new
					// process has a new context.
					report.line("lost", "step", i, "name", step.name());
					send(RESTART, i);
					Process.killProcess(Process.myPid());
					return true;
				}
			}
			report.line("done", "steps", steps.size());
		} catch (IOException | JSONException e) {
			Log.e(LabReport.TAG, "lab failed", e);
			report.line("error", "error", e.toString());
		}
		send(DONE, at[0]);
		return true;
	}

	private static void context(LabReport report) {
		int[] max = new int[1];
		GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, max, 0);
		report.line("context",
				"renderer", GLES20.glGetString(GLES20.GL_RENDERER),
				"vendor", GLES20.glGetString(GLES20.GL_VENDOR),
				"version", GLES20.glGetString(GLES20.GL_VERSION),
				"device", Build.DEVICE,
				"timer", LabGl.extension("GL_EXT_disjoint_timer_query"),
				"floatBlend", LabGl.extension("GL_EXT_float_blend"),
				"floatTargets",
				LabGl.extension("GL_EXT_color_buffer_float"));
	}
}
