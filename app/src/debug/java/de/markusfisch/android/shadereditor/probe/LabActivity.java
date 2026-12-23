package de.markusfisch.android.shadereditor.probe;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;
import android.view.WindowManager;
import android.widget.TextView;

import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.Arrays;

/**
 * Debug builds only: the phone lab (reports/phone-lab/HOW.md). Started as a
 * Test Lab game loop; the report also goes to the file in the intent's
 * data. The extras skip (cases to leave out, by comma), projects (whose
 * programs the engine-start steps build) and load say whether to end with ten minutes of load; without
 * it, the phones named here do.
 */
public class LabActivity extends Activity {
	private static final String[] LOADED = {"e3q", "shiba"};
	// A step that says nothing for this long hangs and is ended.
	private static final long SILENCE_MS = 2 * 60_000;

	private final Handler handler = new Handler(Looper.getMainLooper(),
			this::hear);
	private final long started = SystemClock.elapsedRealtime();
	private final String nonce = "n" + System.nanoTime();
	private LabReport report;
	private OutputStream result;
	private TextView status;
	private ServiceConnection connection;
	private long read;
	private int step = -1;
	private int pid;
	private boolean restarting;
	private boolean load;
	private final Runnable silence = () -> {
		report.line("timeout", "step", step);
		if (pid > 0) {
			Process.killProcess(pid);
		}
	};

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		status = new TextView(this);
		status.setPadding(48, 200, 48, 48);
		setContentView(status);
		load = getIntent().getBooleanExtra("load",
				Arrays.asList(LOADED).contains(Build.DEVICE));
		report = new LabReport(getFilesDir());
		report.file().delete();
		try {
			Uri uri = getIntent().getData();
			if (uri != null) {
				result = getContentResolver().openOutputStream(uri, "w");
			}
		} catch (IOException e) {
			Log.e(LabReport.TAG, "no result file", e);
		}
		ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
		getSystemService(ActivityManager.class).getMemoryInfo(memory);
		report.line("device", "manufacturer", Build.MANUFACTURER, "model",
				Build.MODEL, "device", Build.DEVICE, "sdk",
				Build.VERSION.SDK_INT, "fingerprint", Build.FINGERPRINT,
				"ram", memory.totalMem, "load", load);
		connect(0);
	}

	private void connect(int from) {
		connection = new ServiceConnection() {
			private boolean sent;

			@Override
			public void onServiceConnected(ComponentName name,
					IBinder binder) {
				if (sent) {
					return;
				}
				sent = true;
				Message message = Message.obtain();
				message.arg1 = from;
				message.replyTo = new Messenger(handler);
				Bundle data = new Bundle();
				data.putLong("started", started);
				data.putString("nonce", nonce);
				data.putBoolean("load", load);
				data.putString("skip", getIntent().getStringExtra("skip"));
				data.putString("projects",
						getIntent().getStringExtra("projects"));
				message.setData(data);
				try {
					binder.linkToDeath(() -> handler.post(LabActivity.this
							::died), 0);
					new Messenger(binder).send(message);
				} catch (RemoteException e) {
					Log.e(LabReport.TAG, "not sent", e);
				}
			}

			@Override
			public void onServiceDisconnected(ComponentName name) {
			}
		};
		// A new address each time, so that it is a new connection.
		Intent intent = new Intent(this, LabService.class)
				.setData(Uri.parse("lab://" + from));
		if (!bindService(intent, connection,
				BIND_AUTO_CREATE | BIND_IMPORTANT)) {
			report.line("done", "error", "bindService failed");
			end();
			return;
		}
		handler.postDelayed(silence, SILENCE_MS);
	}

	private boolean hear(Message message) {
		handler.removeCallbacks(silence);
		pid = message.arg2;
		switch (message.what) {
			case LabService.BEGIN -> step = message.arg1;
			case LabService.RESTART -> restarting = true;
			case LabService.DONE -> {
				end();
				return true;
			}
			default -> {
			}
		}
		handler.postDelayed(silence, SILENCE_MS);
		drain();
		status.setText("Phone lab\nstep " + step);
		return true;
	}

	private void died() {
		if (connection == null) {
			return;
		}
		handler.removeCallbacks(silence);
		unbindService(connection);
		if (!restarting) {
			report.line("died", "step", step);
		}
		restarting = false;
		drain();
		connect(step + 1);
	}

	private void end() {
		handler.removeCallbacks(silence);
		drain();
		if (connection != null) {
			unbindService(connection);
			connection = null;
		}
		try {
			if (result != null) {
				result.close();
			}
		} catch (IOException e) {
			Log.e(LabReport.TAG, "not closed", e);
		}
		finish();
	}

	// Copies what both processes wrote since last time to the result file.
	private void drain() {
		if (result == null || !report.file().exists()) {
			return;
		}
		try (RandomAccessFile in = new RandomAccessFile(report.file(), "r")) {
			byte[] bytes = new byte[(int) (in.length() - read)];
			in.seek(read);
			in.readFully(bytes);
			read += bytes.length;
			result.write(bytes);
			result.flush();
		} catch (IOException e) {
			Log.e(LabReport.TAG, "not copied", e);
		}
	}
}
