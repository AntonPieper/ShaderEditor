package de.markusfisch.android.shadereditor.probe;

import android.app.Service;
import android.content.Intent;
import android.opengl.EGL14;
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
	private static final double CASES_END = 660;
	private static final double WARM_FROM = 360;
	private static final double LOAD_SECONDS = 600;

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

	private static List<Named> steps(JSONArray cases, LabReport report,
			LabService service, int[] at, String nonce, boolean load, String[] projects)
			throws JSONException {
		List<Named> steps = new ArrayList<>();
		Runnable beat = () -> service.send(BEAT, at[0]);
		addCases(steps, cases, "cold", false, "forms", "alive", "bits", "empty",
				"particles", "meet");
		steps.add(new Named("engine builds", r ->
				new LabEngine(service, report, beat, nonce, projects).builds()));
		steps.add(new Named("restart", r -> {
		}));
		steps.add(new Named("engine new process", r ->
				new LabEngine(service, report, beat, nonce, projects)
						.buildsInNewProcess()));
		steps.add(new Named("engine gap", r ->
				new LabEngine(service, report, beat, nonce, projects).gap()));
		steps.add(new Named("engine warm-up", r ->
				new LabEngine(service, report, beat, nonce, projects).warmUp()));
		steps.add(new Named("engine timer", r -> LabEngine.timer(r, report,
				"react-today", "rest-push", "once-push", "meet-events-from0",
				"alive-128", "group-1-16")));
		addCases(steps, cases, "cold", false, "passes", "group", "points",
				"table", "code", "tiles", "cover", "sleep");
		steps.add(new Named("load to warm", r -> {
			r.beat = beat;
			r.load(WARM_FROM, "react-today", "rest-push", "alive-128");
		}));
		addCases(steps, cases, "warm", true, "alive", "bits", "empty");
		if (load) {
			steps.add(new Named("load ten minutes", r -> {
				r.beat = beat;
				r.load(r.seconds() + LOAD_SECONDS, "react-today", "rest-push",
						"alive-128", "empty-quads-32766");
			}));
		}
		return steps;
	}

	// A warm case runs even past the end of the cold ones.
	private static void addCases(List<Named> steps, JSONArray cases,
			String pass, boolean always, String... groups)
			throws JSONException {
		for (String group : groups) {
			for (int i = 0; i < cases.length(); ++i) {
				JSONObject c = cases.getJSONObject(i);
				if (!c.getString("group").equals(group)) {
					continue;
				}
				String id = c.getString("id");
				steps.add(new Named(pass + " " + id, r -> {
					if (!always && r.seconds() > CASES_END) {
						throw new IllegalStateException("out of time");
					}
					r.measure(id, pass);
				}));
			}
		}
	}

	private boolean run(Message message) {
		back = message.replyTo;
		int from = message.arg1;
		long started = message.getData().getLong("started");
		String nonce = message.getData().getString("nonce");
		boolean load = message.getData().getBoolean("load");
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
				if (step.name().equals("restart")) {
					if (gl != null) {
						runner.close();
						gl.close();
						gl = null;
					}
					// Writes the driver's cache out before the end.
					EGL14.eglTerminate(EGL14.eglGetDisplay(
							EGL14.EGL_DEFAULT_DISPLAY));
					send(RESTART, i);
					Process.killProcess(Process.myPid());
					return true;
				}
				boolean engine = step.name().startsWith("engine") &&
						!step.name().equals("engine timer");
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
