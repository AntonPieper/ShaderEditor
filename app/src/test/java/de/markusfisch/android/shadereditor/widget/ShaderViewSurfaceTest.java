package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.SurfaceTexture;
import android.opengl.GLSurfaceView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.egl.EGLSurface;

// The surface a view draws on is made as GLSurfaceView makes it, but for
// one that is made ready out of sight.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ShaderViewSurfaceTest {
	private static final class Display extends EGLDisplay {
	}

	private static final class Config extends EGLConfig {
	}

	private static final class Surface extends EGLSurface {
	}

	private static final EGLDisplay DISPLAY = LastingEngineTest.made(
			Display.class);
	private static final EGLConfig CONFIG = LastingEngineTest.made(
			Config.class);
	private static final EGLSurface SURFACE = LastingEngineTest.made(
			Surface.class);

	// Each call with what it was given.
	private final List<List<Object>> calls = new ArrayList<>();
	private RuntimeException fails;
	private final EGL10 egl = (EGL10) Proxy.newProxyInstance(
			EGL10.class.getClassLoader(), new Class<?>[]{EGL10.class},
			(proxy, method, args) -> {
				var call = new ArrayList<Object>(List.of(method.getName()));
				call.addAll(Arrays.asList(args));
				calls.add(call);
				if (fails != null) {
					throw fails;
				}
				return method.getReturnType() == boolean.class
						? (Object) true : SURFACE;
			});
	private final ShaderView view = new ShaderView(
			RuntimeEnvironment.getApplication());
	private final Object window = new Object();

	@Test
	public void itIsMadeAsGLSurfaceViewMakesIt() {
		var ours = factory();
		GLSurfaceView.EGLWindowSurfaceFactory androids =
				ReflectionHelpers.callConstructor(ReflectionHelpers.loadClass(
						getClass().getClassLoader(), "android.opengl." +
								"GLSurfaceView$DefaultWindowSurfaceFactory")
						.asSubclass(GLSurfaceView.EGLWindowSurfaceFactory
								.class), new ClassParameter<?>[0]);
		for (var error : new RuntimeException[]{null,
				new IllegalArgumentException()}) {
			fails = error;
			var expected = androids.createWindowSurface(egl, DISPLAY, CONFIG,
					window);
			assertSame(expected, ours.createWindowSurface(egl, DISPLAY,
					CONFIG, window));
			assertSame(error == null ? SURFACE : null, expected);
		}
		fails = null;
		androids.destroySurface(egl, DISPLAY, SURFACE);
		ours.destroySurface(egl, DISPLAY, SURFACE);
		assertEquals(6, calls.size());
		for (int i = 0; i < calls.size(); i += 2) {
			assertEquals(calls.get(i), calls.get(i + 1));
		}
	}

	@Test
	public void madeReadyItLeavesTheWindowAlone() {
		var factory = factory();
		ReflectionHelpers.setField(view, "warming", true);
		assertSame(SURFACE, factory.createWindowSurface(egl, DISPLAY, CONFIG,
				window));
		assertTrue(calls.get(0).get(3) instanceof SurfaceTexture);
		factory.destroySurface(egl, DISPLAY, SURFACE);
		assertNull(ReflectionHelpers.getField(factory, "unseen"));
		ReflectionHelpers.setField(view, "warming", false);
		factory.createWindowSurface(egl, DISPLAY, CONFIG, window);
		assertSame(window, calls.get(2).get(3));
	}

	private GLSurfaceView.EGLWindowSurfaceFactory factory() {
		return ReflectionHelpers.getField(view, "mEGLWindowSurfaceFactory");
	}
}
