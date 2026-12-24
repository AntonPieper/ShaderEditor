package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.camera.core.CameraSelector;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

// When a listener holds the camera: it does while the arbiter's holder is
// not the client that asked before it.
@RunWith(RobolectricTestRunner.class)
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
	private final CameraListener listener = new CameraListener(1,
			CameraSelector.LENS_FACING_BACK, 8, 4, 0, application, arbiter);
	// Gone, so that no camera is opened once CameraX answers, which it may
	// do in any turn of the main thread.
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
