package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.util.Size;

import androidx.annotation.NonNull;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.CameraState;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

import com.google.common.util.concurrent.ListenableFuture;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;

// When a listener holds the camera: it does while the arbiter's holder is
// not the client that asked before it.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class CameraRestTest {
	private final Application application =
			RuntimeEnvironment.getApplication();
	private final CameraArbiter arbiter = new CameraArbiter();
	private final CameraArbiter.Client other = new CameraArbiter.Client() {
		@Override
		public void acquire() {
		}

		@Override
		public void release() {
		}
	};
	// CameraX itself is one for the process and answers when it likes, also
	// a test after the one that started it. Here it answers when told.
	private final List<Start> starts = new ArrayList<>();
	private final CameraListener listener = new CameraListener(1,
			CameraSelector.LENS_FACING_BACK, 8, 4, 0, application, arbiter) {
		@NonNull
		@Override
		ListenableFuture<ProcessCameraProvider> startCameraX() {
			var start = new Start();
			starts.add(start);
			return start;
		}
	};
	private final LifecycleOwner owner = new LifecycleOwner() {
		private final LifecycleRegistry registry = new LifecycleRegistry(this);

		{
			registry.setCurrentState(Lifecycle.State.CREATED);
			registry.setCurrentState(Lifecycle.State.DESTROYED);
		}

		@NonNull
		@Override
		public Lifecycle getLifecycle() {
			return registry;
		}
	};
	private int asked;

	@Before
	public void holdByAnother() {
		arbiter.request(other);
	}

	@Test
	public void restingGivesTheCameraBackAndPlayTakesItAgain() {
		allow();
		register();
		assertTaken();
		listener.setResting(true);
		listener.setResting(true);
		idle();
		assertGivenBack();
		listener.setResting(false);
		idle();
		assertTaken();
		assertEquals(0, asked);
	}

	@Test
	public void playBeforeItClosedKeepsIt() {
		allow();
		register();
		listener.setResting(true);
		listener.setResting(false);
		idle();
		assertTaken();
		listener.unregister();
		idle();
		assertGivenBack();
	}

	@Test
	public void restingFromTheStartOpensNothing() {
		allow();
		listener.setResting(true);
		register();
		assertGivenBack();
	}

	@Test
	public void anAnswerUnderAPauseOpensNothingUntilPlay() {
		register();
		listener.setResting(true);
		allow();
		listener.permissionGranted();
		idle();
		assertGivenBack();
		listener.setResting(false);
		idle();
		assertTaken();
		assertEquals(1, asked);
	}

	@Test
	public void aRefusedCameraStaysAndIsNotAskedForAgain() {
		register();
		for (int i = 0; i < 2; ++i) {
			listener.setResting(true);
			listener.setResting(false);
		}
		idle();
		assertGivenBack();
		assertEquals(1, asked);
	}

	// Allowed in the settings, or for a wallpaper in the app: nothing but
	// the return tells of it.
	@Test
	public void aCameraAllowedWhileAwayIsTakenOnTheReturn() {
		register();
		listener.setResting(true);
		idle();
		allow();
		idle();
		assertGivenBack();
		listener.setResting(false);
		idle();
		assertTaken();
		assertEquals(1, asked);
		listener.unregister();
		listener.setResting(false);
		idle();
		assertGivenBack();
	}

	@Test
	public void aCameraXThatDoesNotStartIsSaid() {
		arbiter.withdraw(other);
		allow();
		var running = new LifecycleOwner() {
			private final LifecycleRegistry registry =
					new LifecycleRegistry(this);

			@NonNull
			@Override
			public Lifecycle getLifecycle() {
				return registry;
			}
		};
		running.registry.setCurrentState(Lifecycle.State.RESUMED);
		int[] told = new int[1];
		listener.setOnPicture(() -> ++told[0]);
		listener.register(running, () -> ++asked);
		idle();
		assertEquals(0, told[0]);
		starts.get(0).run();
		idle();
		assertEquals(1, told[0]);
		assertNotNull(listener.takeFailure());
		assertNull(arbiter.getHolder());
		// Tried again on the return.
		listener.setResting(true);
		listener.setResting(false);
		idle();
		assertEquals(2, starts.size());
		starts.get(1).run();
		idle();
		assertEquals(2, told[0]);
		assertNotNull(listener.takeFailure());
	}

	// It answers while the camera rests, or once it was taken anew.
	@Test
	public void anAnswerThatComesLateTakesNothingAndSaysNothing() {
		allow();
		register();
		listener.setResting(true);
		idle();
		starts.get(0).run();
		idle();
		assertGivenBack();
		assertNull(listener.takeFailure());
		listener.setResting(false);
		idle();
		assertTaken();
		assertEquals(2, starts.size());
		listener.unregister();
		idle();
		starts.get(1).run();
		idle();
		assertGivenBack();
		assertNull(listener.takeFailure());
	}

	// It fails once it is run.
	private static final class Start
			extends FutureTask<ProcessCameraProvider>
			implements ListenableFuture<ProcessCameraProvider> {
		private Runnable answer;

		Start() {
			super(() -> {
				throw new IllegalStateException("none");
			});
		}

		@Override
		public void addListener(@NonNull Runnable listener,
				@NonNull Executor executor) {
			answer = () -> executor.execute(listener);
		}

		@Override
		protected void done() {
			answer.run();
		}
	}

	// Such as one in use elsewhere, or switched off by a policy.
	@Test
	public void anErrorOfTheOpenCameraIsSaid() {
		int[] told = new int[1];
		listener.setOnPicture(() -> ++told[0]);
		listener.heard(CameraState.create(CameraState.Type.OPENING));
		assertNull(listener.takeFailure());
		listener.heard(CameraState.create(CameraState.Type.PENDING_OPEN,
				CameraState.StateError.create(
						CameraState.ERROR_CAMERA_IN_USE)));
		assertEquals(1, told[0]);
		assertNotNull(listener.takeFailure());
	}

	// What was not taken yet is outdated by what comes after it.
	@Test
	public void anOpenCameraOutdatesItsError() {
		var error = CameraState.create(CameraState.Type.PENDING_OPEN,
				CameraState.StateError.create(
						CameraState.ERROR_CAMERA_IN_USE));
		var open = CameraState.create(CameraState.Type.OPEN);
		listener.heard(error);
		listener.heard(open);
		assertNull(listener.takeFailure());
		assertTrue(listener.takeOpened());
		assertFalse(listener.takeOpened());
		listener.heard(open);
		listener.heard(error);
		assertFalse(listener.takeOpened());
		assertNotNull(listener.takeFailure());
	}

	// The picture that asked for the camera takes it at once, while the one
	// that had it, such as the wallpaper, still draws.
	@Test
	public void aDisplacedCameraIsNotReadAnyMore() {
		var listener = new CameraListener(1,
				CameraSelector.LENS_FACING_BACK, 8, 4, 0, application,
				arbiter) {
			@NonNull
			@Override
			ListenableFuture<ProcessCameraProvider> startCameraX() {
				return new NoAnswer();
			}
		};
		allow();
		listener.register(owner, () -> ++asked);
		idle();
		assertTaken();
		var texture = new Stream();
		listener.follow(texture, new Size(8, 4));
		texture.announce();
		assertTrue(listener.update());
		assertEquals(1, texture.updates);
		arbiter.request(new CameraArbiter.Client() {
			@Override
			public void acquire() {
			}

			@Override
			public void release() {
			}
		});
		// Its last picture stands.
		assertTrue(listener.update());
		assertEquals(1, texture.updates);
	}

	@Test
	public void aFrameNotTakenIsNoPictureOfTheNextStream() {
		int[] told = new int[1];
		listener.setOnPicture(() -> ++told[0]);
		var first = new Stream();
		listener.follow(first, new Size(8, 4));
		first.announce();
		assertEquals(1, told[0]);
		var second = new Stream();
		listener.follow(second, new Size(8, 4));
		assertFalse(listener.update());
		// Announced before the change, told after it.
		first.announce();
		assertEquals(1, told[0]);
		assertFalse(listener.update());
		second.announce();
		assertEquals(2, told[0]);
		assertTrue(listener.update());
	}

	// Rested and woken, CameraX asks for a new one, whose stamp is 0 until
	// its first frame.
	@Test
	public void aStreamWithoutAFrameYetIsNoPicture() {
		var stamps = new ArrayList<Long>();
		var first = new Stream();
		listener.follow(first, new Size(8, 4));
		first.stamp = 1000;
		first.announce();
		assertTrue(listener.update());
		assertTrue(listener.takeFresh());
		var second = new Stream();
		listener.follow(second, new Size(8, 4));
		assertTrue(listener.update());
		assertFalse(listener.takeFresh());
		second.stamp = 5000;
		second.announce();
		assertTrue(listener.update());
		assertTrue(listener.takeFresh());
		listener.takeExposures(true, (stamp, seconds, iso) ->
				stamps.add(stamp));
		assertEquals(List.of(1000L, 5000L), stamps);
	}

	// CameraX that is still starting.
	private static final class NoAnswer
			extends FutureTask<ProcessCameraProvider>
			implements ListenableFuture<ProcessCameraProvider> {
		NoAnswer() {
			super(() -> null);
		}

		@Override
		public void addListener(@NonNull Runnable listener,
				@NonNull Executor executor) {
		}
	}

	private static final class Stream extends SurfaceTexture {
		int updates;
		long stamp;
		private OnFrameAvailableListener listener;

		Stream() {
			super(1);
		}

		void announce() {
			listener.onFrameAvailable(this);
		}

		@Override
		public void setOnFrameAvailableListener(
				OnFrameAvailableListener listener, Handler handler) {
			this.listener = listener;
		}

		@Override
		public void updateTexImage() {
			++updates;
		}

		@Override
		public long getTimestamp() {
			return stamp;
		}
	}

	private void allow() {
		shadowOf(application).grantPermissions(Manifest.permission.CAMERA);
	}

	private void register() {
		listener.register(owner, () -> ++asked);
		idle();
	}

	private void assertTaken() {
		assertNotSame(other, arbiter.getHolder());
	}

	private void assertGivenBack() {
		assertSame(other, arbiter.getHolder());
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
