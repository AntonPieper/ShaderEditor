package de.markusfisch.android.shadereditor.opengl;

import android.Manifest;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.core.CameraSelector;

import de.markusfisch.android.shadereditor.hardware.CameraListener;
import de.markusfisch.android.shadereditor.project.Said;

final class CameraSource implements Counted {
	// The texture the camera streams into, for the camera sampler of
	// this name.
	record Binding(@NonNull String sampler, @NonNull GlExternalTexture texture) {
	}

	static final Key<CameraSource> KEY = CameraSource::new;

	final float[] orientation = new float[4];
	final float[] addent = new float[2];
	boolean open;
	// Whether it gave its orientation since it started: before that, its
	// texture is empty.
	boolean seen;
	// A turn from one landscape to the other does not change the surface,
	// so only the display tells of it.
	private final DeviceRotation turn = new DeviceRotation();
	private Runnable unwatch = () -> {
	};
	private EngineHost host;
	private UniformSources sources;
	@Nullable
	private CameraListener listener;
	// The listener's texture has a picture, or it never will.
	private boolean pictured;
	private boolean failed;
	// Paused, it runs until it gave a picture.
	private boolean wanted;
	// So many frames more it runs then for what it tells of that picture,
	// where a file lists it.
	static final int PATIENCE = 30;
	private int patience;
	boolean listed;
	// Pictures that came into the texture.
	private long pictures;
	// A row for each of them, but for the last ones, that wait for theirs.
	final Readings exposures = new Readings(2, false);
	int waiting;
	// What was said of a camera that could not be had, while it holds.
	@Nullable
	private Said warning;

	CameraSource() {
		exposures.setPictures();
	}

	@Override
	public void start(@NonNull EngineHost host, @NonNull UniformSources sources) {
		this.host = host;
		this.sources = sources;
		if (host.cameraOwner() == null) {
			sources.warn(Said.Kind.NO_CAMERA);
			return;
		}
		reopen();
		// The watch tells of the default display: the camera's rotation is
		// that of the host's, which may be another.
		unwatch = sources.sensors().watchScreenTurn(
				ignored -> turn.record(host.screenTurn()));
	}

	@Override
	public void stop() {
		unwatch.run();
		close();
	}

	@Override
	public void update(long now) {
		int rotation = turn.take();
		if (rotation >= 0) {
			sources.setDeviceRotation(rotation);
			reopen();
		}
		if (listener != null) {
			boolean came = listener.update();
			if (listener.takeFresh()) {
				++pictures;
			}
			takeExposures(false);
			if (came && wanted && listed && waiting > 0 && --patience > 0) {
				// The next frame looks again.
				sources.onPicture.run();
			} else if (came) {
				pictured = true;
				wanted = false;
				if (sources.stands || sources.paused) {
					listener.setResting(true);
				}
			}
			// Stays: a camera that rests gave the numbers of its picture.
			open |= listener.getOrientation(orientation, addent);
			seen |= open;
			if (listener.takeOpened()) {
				failed = false;
				takeBackWarning();
			}
			Said failure = listener.takeFailure();
			if (failure != null) {
				failed = true;
				// A picture that stands is not waited for, nor is the
				// camera held for it.
				wanted = false;
				if (sources.paused) {
					listener.setResting(true);
				}
				takeBackWarning();
				sources.warn(failure);
				warning = failure;
			}
		}
	}

	@Override
	public long total() {
		return pictures;
	}

	// Only one camera is open. One that rests is there all the same.
	@Override
	public boolean lacks(@NonNull String name) {
		var binding = sources.getCameraBinding();
		String sampler = name.startsWith(UniformTable.CAMERA_FRONT)
				? UniformTable.CAMERA_FRONT
				: UniformTable.CAMERA_BACK;
		return host.cameraOwner() == null || failed || binding == null ||
				!sampler.equals(binding.sampler()) ||
				!seen && listener != null && !listener.hasPermission();
	}

	private void takeExposures(boolean last) {
		waiting = listener.takeExposures(last, (stamp, seconds, iso) ->
				exposures.add(new float[]{seconds, iso}, stamp));
	}

	private void takeBackWarning() {
		if (warning != null) {
			sources.takeBack(warning);
			warning = null;
		}
	}

	// Under a pause: opens it for one picture, where it has none yet.
	void awaitPicture() {
		if (coming()) {
			// Asked in each frame until it is there.
			patience = wanted ? patience : PATIENCE;
			wanted = true;
			rest();
		}
	}

	// Woken, the listener tries again by itself. Under a pause it rests, so
	// it is opened for the picture that it could not give before.
	@Override
	public void retry() {
		if (failed && sources.paused && listener != null &&
				listener.hasPermission()) {
			failed = false;
			awaitPicture();
		}
	}

	boolean awaited() {
		return wanted && coming();
	}

	// Whether its first picture is still to come.
	boolean coming() {
		return listener != null && !pictured && !failed;
	}

	// A resting camera is closed. Its listener stays, and with it the
	// answer to the permission question. Where the host draws on demand, it
	// rests only once there is a picture to stand with.
	void rest() {
		wanted &= sources.paused;
		if (listener != null) {
			// Hidden first: update() needs the context to be current.
			listener.setResting(sources.hidden || !wanted &&
					(sources.paused || sources.stands && listener.update()));
		}
	}

	// The screen goes that its camera is bound to: the next one opens it.
	void leaveScreen() {
		close();
	}

	boolean isClosed() {
		return listener == null;
	}

	void reopen() {
		close();
		turn.reset(sources.getDeviceRotation());

		var binding = sources.getCameraBinding();
		int renderWidth = sources.getRenderWidth();
		int renderHeight = sources.getRenderHeight();
		if (binding == null || renderWidth <= 0 || renderHeight <= 0) {
			return;
		}
		var owner = host.cameraOwner();
		if (owner == null) {
			return;
		}

		var texture = binding.texture();
		if (!texture.isValid()) {
			return;
		}

		int lensFacing = UniformTable.CAMERA_BACK.equals(binding.sampler())
				? CameraSelector.LENS_FACING_BACK
				: CameraSelector.LENS_FACING_FRONT;
		var listener = host.camera(texture.getId(), lensFacing,
				renderWidth, renderHeight, sources.getDeviceRotation());
		this.listener = listener;
		pictured = false;
		failed = false;
		listener.setOnPicture(sources.onPicture);
		listener.setResting(sources.paused && !wanted);
		listener.register(owner, () -> {
			if (!host.onPermissionNeeded(Manifest.permission.CAMERA,
					listener::permissionGranted,
					() -> listener.fail(
							Said.of(Said.Kind.CAMERA_PERMISSION)))) {
				listener.fail(Said.of(Said.Kind.CAMERA_ASK));
			}
		});
	}

	private void close() {
		open = false;
		if (listener != null) {
			// Its picture may stay in the texture.
			takeExposures(true);
			listener.unregister();
			listener = null;
		}
	}
}
