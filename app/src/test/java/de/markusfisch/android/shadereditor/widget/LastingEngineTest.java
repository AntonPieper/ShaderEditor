package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.res.Configuration;

import androidx.lifecycle.ViewModelProvider;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGL11;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.opengles.GL;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;

// The context between two views, on a made up EGL that notes its calls; and
// the engine of the app's screen over a turn.
@RunWith(RobolectricTestRunner.class)
public class LastingEngineTest {
	@Rule
	public final Screens screens = new Screens();

	private final List<String> calls = new ArrayList<>();
	private final EGLDisplay display = made(Display.class);
	private final EGLContext context = context();
	// Its users, as a view that draws is one.
	private int users = 1;
	private boolean current = true;
	// The context current on the thread that asked last.
	private Object bound;
	private int error = EGL11.EGL_CONTEXT_LOST;
	private final EGL10 egl = (EGL10) Proxy.newProxyInstance(
			EGL10.class.getClassLoader(), new Class<?>[]{EGL10.class},
			(proxy, method, args) -> switch (method.getName()) {
				case "eglInitialize" -> {
					++users;
					yield true;
				}
				case "eglTerminate" -> {
					--users;
					yield true;
				}
				case "eglDestroyContext" -> {
					// Still a user, or nothing is there to be ended.
					assertTrue(users > 0);
					calls.add("destroy");
					yield true;
				}
				case "eglMakeCurrent" -> {
					if (args[3] == EGL10.EGL_NO_CONTEXT || current) {
						bound = args[3];
					}
					yield current;
				}
				case "eglGetError" -> error;
				default -> throw new AssertionError(method.getName());
			});
	private final LastingEngine lasting = new LastingEngine();

	private static class Display extends EGLDisplay {
	}

	private static class Context extends EGLContext {
		@Override
		public GL getGL() {
			return null;
		}
	}

	// Robolectric has one EGLContext for all tests, but a GL of its own, once
	// a test ran a GL thread: a class that names both is to come from where
	// EGLContext does.
	private static EGLContext context() {
		try {
			return (EGLContext) made(Class.forName(Context.class.getName(),
					false, EGLContext.class.getClassLoader()));
		} catch (ClassNotFoundException e) {
			throw new AssertionError(e);
		}
	}

	// The constructors of the SDK that tests compile with only throw.
	static <T> T made(Class<T> type) {
		try {
			Class<?> maker = Class.forName("sun.misc.Unsafe");
			Field only = maker.getDeclaredField("theUnsafe");
			only.setAccessible(true);
			return type.cast(maker.getMethod("allocateInstance", Class.class)
					.invoke(only.get(null), type));
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	// The view that goes stops using the display once its context is kept.
	private void go() {
		assertTrue(lasting.keep(egl, display, context));
		--users;
		assertEquals(1, users);
	}

	@Test
	public void theNextViewTakesTheContextOnce() {
		assertNull(lasting.take(egl));
		for (int turn = 0; turn < 3; ++turn) {
			go();
			++users;
			assertSame(context, lasting.take(egl));
			assertEquals(1, users);
			assertNull(lasting.take(egl));
		}
		assertEquals(List.of(), calls);
	}

	// The view binds it with its surface. Where none can be made, its thread
	// ends without another call, and no other could bind it.
	@Test
	public void aContextTakenIsNotCurrentYet() {
		go();
		++users;
		assertSame(context, lasting.take(egl));
		assertNull(bound);
	}

	@Test
	public void aLostContextIsNotTaken() {
		go();
		++users;
		current = false;
		assertNull(lasting.take(egl));
		assertEquals(List.of("destroy"), calls);
		assertEquals(1, users);
	}

	// Some devices make none current without a surface.
	@Test
	public void aContextThatNeedsASurfaceIsTaken() {
		go();
		++users;
		current = false;
		error = EGL10.EGL_BAD_MATCH;
		assertSame(context, lasting.take(egl));
		assertEquals(List.of(), calls);
	}

	@Test
	public void leavingBetweenTwoViewsEndsIt() {
		assertTrue(lasting.leave());
		go();
		lasting.onCleared();
		assertEquals(List.of("destroy"), calls);
		assertEquals(0, users);
		assertNull(lasting.take(egl));
	}

	// The view ends its context itself.
	@Test
	public void leavingForGoodKeepsNothing() {
		lasting.onCleared();
		assertFalse(lasting.leave());
		assertFalse(lasting.keep(egl, display, context));
		assertEquals(1, users);
	}

	@Test
	public void theScreenMadeAgainHasTheEngineAndNothingHoldsTheOneBefore()
			throws ReflectiveOperationException {
		var screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		MainActivity before = screen.get();
		LastingEngine lasts = of(before);
		var engine = lasts.engine;
		ShaderView view = before.findViewById(R.id.preview);
		assertSame(engine, view.getEngine());

		var turned = new Configuration(
				before.getResources().getConfiguration());
		turned.orientation = Configuration.ORIENTATION_LANDSCAPE;
		screen.configurationChange(turned);

		assertNotSame(before, screen.get());
		assertSame(lasts, of(screen.get()));
		assertSame(engine, lasts.engine);
		ShaderView next = screen.get().findViewById(R.id.preview);
		assertSame(engine, next.getEngine());
		assertNotSame(engine, view.getEngine());
		assertNull(way(lasts, before));
	}

	private static LastingEngine of(MainActivity activity) {
		return new ViewModelProvider(activity).get(LastingEngine.class);
	}

	// How from holds of, over the app's own objects and what they collect,
	// but for what stands to tell of an Undo until the next drawer.
	private static String way(Object from, Object of)
			throws ReflectiveOperationException {
		var seen = Collections.newSetFromMap(
				new IdentityHashMap<Object, Boolean>());
		var ways = new IdentityHashMap<Object, String>();
		var next = new ArrayDeque<Object>();
		ways.put(from, "");
		next.add(from);
		while (!next.isEmpty()) {
			Object at = next.remove();
			if (at == of) {
				return ways.get(at);
			}
			if (at instanceof ProjectHolds.Shared || !seen.add(at)) {
				continue;
			}
			for (Object held : heldBy(at)) {
				if (held != null && ways.putIfAbsent(held, ways.get(at) +
						" > " + held.getClass().getName()) == null) {
					next.add(held);
				}
			}
		}
		return null;
	}

	private static List<Object> heldBy(Object at)
			throws ReflectiveOperationException {
		var held = new ArrayList<>();
		if (at instanceof Object[] all) {
			Collections.addAll(held, all);
		} else if (at instanceof Map<?, ?> map) {
			held.addAll(new ArrayList<>(map.keySet()));
			held.addAll(new ArrayList<>(map.values()));
		} else if (at instanceof java.util.Collection<?> all) {
			held.addAll(new ArrayList<>(all));
		} else if (at instanceof AtomicReference<?> reference) {
			held.add(reference.get());
		}
		for (Class<?> type = at.getClass(); type != null &&
				type.getName().startsWith("de.markusfisch.");
				type = type.getSuperclass()) {
			for (Field field : type.getDeclaredFields()) {
				if (!field.getType().isPrimitive() &&
						!Modifier.isStatic(field.getModifiers())) {
					field.setAccessible(true);
					held.add(field.get(at));
				}
			}
		}
		return held;
	}
}
