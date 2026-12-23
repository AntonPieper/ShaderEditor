package de.markusfisch.android.shadereditor.activity;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import java.util.List;

import de.markusfisch.android.shadereditor.activity.managers.FullScreenRules;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.widget.ShaderView;

public class PreviewActivity extends AppCompatActivity {
	public static class RenderStatus {
		private volatile int fps;
		private volatile List<ProjectDiagnostic> infoLog;
		// Guarded by this.
		private byte[] thumbnail;
		private boolean taken;
		private ShaderEngine.ThumbnailCallback whenTaken;

		RenderStatus() {
			reset();
		}

		public synchronized void reset() {
			fps = 0;
			infoLog = null;
			thumbnail = null;
			taken = false;
			whenTaken = null;
		}

		public int getFps() {
			return fps;
		}

		public List<ProjectDiagnostic> getInfoLog() {
			return infoLog;
		}

		public synchronized byte[] getThumbnail() {
			return thumbnail;
		}

		// Main thread, as the preview is left: a thumbnail is asked for.
		synchronized void awaitThumbnail() {
			taken = false;
		}

		// Any thread, with the answer to the thumbnail asked for last.
		public void setThumbnail(byte[] thumbnail) {
			ShaderEngine.ThumbnailCallback callback;
			synchronized (this) {
				this.thumbnail = thumbnail;
				taken = true;
				callback = whenTaken;
				whenTaken = null;
			}
			if (callback != null) {
				callback.onThumbnail(thumbnail);
			}
		}

		// Main thread. callback gets the thumbnail taken as the preview
		// was left, or null, at once or later on the GL thread; until
		// reset() drops it.
		public void whenThumbnailTaken(
				@NonNull ShaderEngine.ThumbnailCallback callback) {
			byte[] png;
			synchronized (this) {
				if (!taken) {
					whenTaken = callback;
					return;
				}
				png = thumbnail;
			}
			callback.onThumbnail(png);
		}
	}

	public static final String FRAGMENT_SHADER = "fragment_shader";
	public static final String QUALITY = "quality";
	public static volatile RenderStatus renderStatus = new RenderStatus();
	private final RenderStatus status = new RenderStatus();

	private final Runnable finishRunnable = this::finish;

	private ShaderView shaderView;
	private int held = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);

		renderStatus = status;
		shaderView = new ShaderView(this);

		if (!setShaderFromIntent(getIntent())) {
			finish();
			return;
		}
		setResult(RESULT_OK);

		shaderView.getEngine().setListener(
				new ShaderEngine.Listener() {
					@Override
					public void onFramesPerSecond(int fps) {
						// Invoked from the GL thread.
						status.fps = fps;
					}

					@Override
					public void onOrientation(
							@Nullable HostDirective.Orientation orientation) {
						runOnUiThread(() -> hold(orientation));
					}

					@Override
					public void onDiagnostics(@NonNull List<ProjectDiagnostic> infoLog) {
						// Invoked from the GL thread.
						status.infoLog = infoLog;
						if (ProjectDiagnostic.anyError(infoLog)) {
							runOnUiThread(finishRunnable);
						}
					}
				});

		setContentView(shaderView);

		getWindow().getDecorView().setSystemUiVisibility(
				View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
						View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
						View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
						View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
						View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
						View.SYSTEM_UI_FLAG_FULLSCREEN);
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		setIntent(intent);
		status.reset();
		renderStatus = status;

		if (!setShaderFromIntent(intent)) {
			finish();
			return;
		}
	}

	@Override
	protected void onStart() {
		// Don't use onResume()/onPause() because in multi window mode
		// an activity may be paused but should still show animations.
		super.onStart();

		shaderView.onResume();
	}

	@Override
	protected void onPause() {
		super.onPause();

		// The thumbnail is the picture shown as the preview is left. The
		// event runs on the GL thread before it lets go of the surface,
		// which Activity.performStop() does before onStop().
		status.awaitThumbnail();
		var engine = shaderView.getEngine();
		engine.requestThumbnail(status::setThumbnail);
		shaderView.queueEvent(engine::answerThumbnails);
	}

	@Override
	protected void onStop() {
		super.onStop();

		shaderView.onPause();
	}

	// A turn starts the preview anew, but not while the shader says how it
	// is held: the turn it asks for itself must not start it twice. The
	// manifest leaves these changes to this.
	@Override
	public void onConfigurationChanged(@NonNull Configuration config) {
		super.onConfigurationChanged(config);
		if (held == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
			recreate();
		}
	}

	private void hold(@Nullable HostDirective.Orientation orientation) {
		held = FullScreenRules.requested(orientation);
		if (getRequestedOrientation() != held) {
			setRequestedOrientation(held);
		}
	}

	protected ShaderView getShaderView() {
		return shaderView;
	}

	protected boolean setShaderFromIntent(Intent intent) {
		String fragmentShader = intent != null
				? intent.getStringExtra(FRAGMENT_SHADER)
				: null;
		if (shaderView == null || fragmentShader == null) {
			return false;
		}

		shaderView.setShader(fragmentShader, intent.getFloatExtra(QUALITY, 1f));
		return true;
	}
}
