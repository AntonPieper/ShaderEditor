package de.markusfisch.android.shadereditor.hardware;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.util.Size;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.camera.camera2.interop.Camera2Interop;
import androidx.camera.camera2.interop.ExperimentalCamera2Interop;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.CameraState;
import androidx.camera.core.Preview;
import androidx.camera.core.SurfaceRequest;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;

import com.google.common.util.concurrent.ListenableFuture;

import de.markusfisch.android.shadereditor.project.Said;

import java.util.concurrent.ExecutionException;

public class CameraListener {
	/**
	 * What the camera measured with a picture of the texture: its time
	 * stamp, the seconds of its exposure and its ISO, -1 where not known.
	 */
	public interface Rows {
		void row(long stamp, float seconds, float iso);
	}

	private static final CameraArbiter ARBITER = new CameraArbiter();

	public final int facing;

	@NonNull
	private final CameraArbiter arbiter;

	private final int cameraTextureId;
	private final int deviceRotation;
	@NonNull
	private final Context context;
	@NonNull
	private final Size frameSize;
	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	private final CameraArbiter.Client client = new CameraArbiter.Client() {
		@Override
		public void acquire() {
			CameraListener.this.acquire();
		}

		@Override
		public void release() {
			CameraListener.this.release();
		}
	};
	private final Retry waitForPermission = new Retry(this::takeIfAllowed);
	// Main thread only, as below.
	private boolean resting;

	// Main thread only. Between register() and unregister().
	@Nullable
	private LifecycleOwner lifecycleOwner;
	@Nullable
	private ProcessCameraProvider cameraProvider;
	@Nullable
	private Preview preview;
	// The state of the camera bound last, watched while it is bound.
	@Nullable
	private LiveData<CameraState> state;
	private final Observer<CameraState> watcher = this::heard;
	private boolean held;
	private int sensorDegrees;

	// Guarded by this: set on the main thread when the camera is bound,
	// read on the GL thread.
	private final float[] orientation = new float[4];
	private final float[] addent = new float[2];
	private boolean bound;
	// Why the camera cannot be used, or that it is open after all, until
	// taken; the later one holds.
	@Nullable
	private Said failure;
	private boolean opened;

	// Every use of a SurfaceTexture holds surfaceLock. The main thread
	// creates one for each surface request and releases it when CameraX is
	// done with its surface, so the camera never draws into a released one.
	// The GL thread only updates the newest, and stops before CameraX is
	// told to close the camera: updateTexImage() may throw for a frame that
	// was still queued when the camera took its buffers back.
	private final Object surfaceLock = new Object();
	private final Exposures exposures = new Exposures();
	@Nullable
	private SurfaceTexture surfaceTexture;
	private boolean stopped;
	// Guarded by surfaceLock: a frame came, and one is in the texture.
	private boolean arrived;
	private boolean pictured;
	// Guarded by surfaceLock: the time of the picture in the texture, and
	// whether it is one not told of.
	private long latched;
	private boolean fresh;
	// When the first frame came, and when the camera failed or opened: the
	// host has something new to draw.
	private Runnable onPicture = () -> {
	};

	public CameraListener(
			int cameraTextureId,
			int facing,
			int width,
			int height,
			int deviceRotation,
			@NonNull Context context) {
		this(cameraTextureId, facing, width, height, deviceRotation, context,
				ARBITER);
	}

	// With a test's arbiter.
	CameraListener(int cameraTextureId, int facing, int width, int height,
			int deviceRotation, @NonNull Context context,
			@NonNull CameraArbiter arbiter) {
		this.arbiter = arbiter;
		this.cameraTextureId = cameraTextureId;
		this.facing = facing;
		this.context = context;
		this.frameSize = new Size(width, height);
		this.deviceRotation = deviceRotation;
	}

	// Before register().
	public void setOnPicture(@NonNull Runnable onPicture) {
		this.onPicture = onPicture;
	}

	private boolean takeIfAllowed() {
		if (!hasPermission()) {
			return false;
		}
		if (!resting) {
			arbiter.request(client);
		}
		return true;
	}

	// Without the permission, it runs requestPermission on the main
	// thread, and starts on permissionGranted().
	public void register(
			@NonNull LifecycleOwner lifecycleOwner,
			@NonNull Runnable requestPermission) {
		mainHandler.post(() -> {
			this.lifecycleOwner = lifecycleOwner;
			if (!waitForPermission.again()) {
				requestPermission.run();
			}
		});
	}

	// Main thread, after register().
	public void permissionGranted() {
		waitForPermission.again();
	}

	// Any thread. Resting, the camera is given back; after it, taken again,
	// also one that was refused or did not open before, as it may be had
	// now. Nothing is asked anew.
	public void setResting(boolean rest) {
		mainHandler.post(() -> {
			resting = rest;
			if (rest) {
				arbiter.withdraw(client);
			} else if (lifecycleOwner != null) {
				takeIfAllowed();
			}
		});
	}

	public void unregister() {
		mainHandler.post(() -> {
			waitForPermission.stop();
			lifecycleOwner = null;
			arbiter.withdraw(client);
			synchronized (surfaceLock) {
				stopped = true;
				surfaceTexture = null;
			}
		});
	}

	private void acquire() {
		held = true;
		if (cameraProvider != null) {
			bind(cameraProvider);
			return;
		}
		ListenableFuture<ProcessCameraProvider> cameraProviderFuture =
				startCameraX();
		cameraProviderFuture.addListener(() -> {
			try {
				cameraProvider = cameraProviderFuture.get();
			} catch (ExecutionException | InterruptedException e) {
				if (held) {
					giveUp(e);
				}
				return;
			}
			// A stop or a newer renderer may have taken the camera meanwhile.
			if (held) {
				bind(cameraProvider);
			}
		}, ContextCompat.getMainExecutor(context));
	}

	// Apart for a test, where it does not start.
	@NonNull
	ListenableFuture<ProcessCameraProvider> startCameraX() {
		return ProcessCameraProvider.getInstance(context);
	}

	// CameraX 1.6 is the last for Android 6, and has no other way to what a
	// picture was taken with; from 1.7 on it is Camera2Interop.forUseCase().
	@OptIn(markerClass = ExperimentalCamera2Interop.class)
	private void bind(@NonNull ProcessCameraProvider cameraProvider) {
		LifecycleOwner owner = lifecycleOwner;
		if (preview != null || owner == null ||
				owner.getLifecycle().getCurrentState() == Lifecycle.State.DESTROYED) {
			return;
		}
		var builder = new Preview.Builder().setTargetResolution(frameSize);
		new Camera2Interop.Extender<>(builder)
				.setSessionCaptureCallback(exposures);
		Preview preview = builder.build();
		preview.setSurfaceProvider(this::provideSurface);
		CameraSelector cameraSelector = new CameraSelector.Builder()
				.requireLensFacing(facing)
				.build();
		Camera camera;
		try {
			camera = cameraProvider.bindToLifecycle(owner, cameraSelector, preview);
		} catch (IllegalArgumentException | IllegalStateException |
				SecurityException e) {
			// No such lens, no permission any more, or the owner cannot
			// take the use case.
			giveUp(e);
			return;
		}
		this.preview = preview;
		sensorDegrees = camera.getCameraInfo().getSensorRotationDegrees();
		state = camera.getCameraInfo().getCameraState();
		state.observe(owner, watcher);
	}

	// The camera is not to be had; the client it displaced gets it back.
	private void giveUp(@NonNull Exception e) {
		arbiter.withdraw(client);
		fail(cannotOpen(e.getMessage()));
	}

	// An error of the camera, such as one in use elsewhere or switched off
	// by a policy, or that it is open. CameraX goes on trying, so it is
	// kept.
	void heard(@NonNull CameraState state) {
		var error = state.getError();
		if (error != null) {
			fail(cannotOpen("error " + error.getCode()));
		} else if (state.getType() == CameraState.Type.OPEN) {
			synchronized (this) {
				failure = null;
				opened = true;
			}
			onPicture.run();
		}
	}

	@NonNull
	private Said cannotOpen(@Nullable String why) {
		return Said.of(facing == CameraSelector.LENS_FACING_FRONT
				? Said.Kind.FRONT_CAMERA
				: Said.Kind.BACK_CAMERA,
				why != null ? ": " + why : "");
	}

	private void release() {
		held = false;
		synchronized (this) {
			bound = false;
		}
		synchronized (surfaceLock) {
			surfaceTexture = null;
		}
		if (state != null) {
			state.removeObserver(watcher);
			state = null;
		}
		if (preview != null && cameraProvider != null) {
			cameraProvider.unbind(preview);
			// CameraX keeps the last use case of a camera until its next
			// session; without its provider it does not keep this listener.
			preview.setSurfaceProvider(null);
		}
		preview = null;
	}

	private void provideSurface(@NonNull SurfaceRequest surfaceRequest) {
		SurfaceTexture texture;
		Surface surface;
		synchronized (surfaceLock) {
			if (stopped) {
				surfaceRequest.willNotProvideSurface();
				return;
			}
			texture = new SurfaceTexture(cameraTextureId);
			surface = new Surface(texture);
			follow(texture, surfaceRequest.getResolution());
		}
		surfaceRequest.provideSurface(surface,
				ContextCompat.getMainExecutor(context),
				result -> {
					surface.release();
					synchronized (surfaceLock) {
						if (surfaceTexture == texture) {
							surfaceTexture = null;
						}
						texture.release();
					}
				});
	}

	// Apart for a test, which has no camera.
	void follow(@NonNull SurfaceTexture texture, @NonNull Size size) {
		synchronized (surfaceLock) {
			texture.setDefaultBufferSize(size.getWidth(), size.getHeight());
			surfaceTexture = texture;
			// A frame of the one before that was not taken is gone.
			arrived = pictured;
			texture.setOnFrameAvailableListener(this::arrive, mainHandler);
			// Only now the buffer's size is known, and it may change with
			// the next request.
			synchronized (this) {
				CameraOrientation.compute(
						sensorDegrees,
						facing == CameraSelector.LENS_FACING_FRONT,
						deviceRotation,
						size.getWidth(),
						size.getHeight(),
						frameSize.getWidth(),
						frameSize.getHeight(),
						orientation,
						addent);
				bound = true;
			}
		}
	}

	private void arrive(@NonNull SurfaceTexture texture) {
		synchronized (surfaceLock) {
			// Also one told late, of a camera given back since.
			if (arrived || texture != surfaceTexture) {
				return;
			}
			arrived = true;
		}
		onPicture.run();
	}

	// Any thread.
	public boolean hasPermission() {
		return ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
				PackageManager.PERMISSION_GRANTED;
	}

	// False while it waits for the permission or for another renderer to
	// give the camera back.
	public synchronized boolean getOrientation(
			@NonNull float[] matrix,
			@NonNull float[] addent) {
		if (!bound) {
			return false;
		}
		System.arraycopy(orientation, 0, matrix, 0, orientation.length);
		System.arraycopy(this.addent, 0, addent, 0, this.addent.length);
		return true;
	}

	// Any thread.
	public void fail(@NonNull Said said) {
		synchronized (this) {
			failure = said;
			opened = false;
		}
		onPicture.run();
	}

	@Nullable
	public synchronized Said takeFailure() {
		Said said = failure;
		failure = null;
		return said;
	}

	public synchronized boolean takeOpened() {
		boolean result = opened;
		opened = false;
		return result;
	}

	// GL thread. Whether update() put another picture into the texture
	// since this was asked last.
	public boolean takeFresh() {
		synchronized (surfaceLock) {
			boolean result = fresh;
			fresh = false;
			return result;
		}
	}

	// GL thread, after update(). One row for each picture that was in the
	// texture, in their order, once the camera told of it; last: now, told
	// or not. Returns how many pictures still have none.
	public int takeExposures(boolean last, @NonNull Rows rows) {
		return exposures.take(last, rows);
	}

	// GL thread. True once the texture has a picture.
	public boolean update() {
		synchronized (surfaceLock) {
			if (surfaceTexture != null) {
				surfaceTexture.updateTexImage();
				pictured |= arrived;
				long at = surfaceTexture.getTimestamp();
				// 0 before the first frame of a new stream.
				if (pictured && at != 0 && at != latched) {
					latched = at;
					fresh = true;
					exposures.picture(at);
				}
			}
			return pictured;
		}
	}
}