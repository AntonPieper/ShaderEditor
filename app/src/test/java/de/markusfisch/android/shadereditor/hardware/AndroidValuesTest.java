package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.project.AndroidName;

@RunWith(RobolectricTestRunner.class)
public class AndroidValuesTest {
	private static final String BATTERY =
			"android.intent.action.BATTERY_CHANGED ";

	private final Context context = RuntimeEnvironment.getApplication();
	private final Semaphore told = new Semaphore(0);
	private final Runnable changed = told::release;
	private final Executor here = Runnable::run;

	@Before
	public void exported() {
		// Android grants an app its own signature permission.
		shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(
				context.getPackageName() +
						".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION");
	}

	@Test
	public void aSlowGetterHoldsNoOneUp() throws InterruptedException {
		var begun = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var on = new AtomicReference<Thread>();
		var calls = new AtomicInteger();
		var beside = Executors.newSingleThreadExecutor();
		var values = new AndroidValues(() -> {
			on.set(Thread.currentThread());
			calls.incrementAndGet();
			begun.countDown();
			try {
				release.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
			return 7;
		}, changed, beside);
		// Both return while the getter has not answered.
		values.ask();
		values.ask();
		assertEquals(0, values.count());
		assertEquals(0f, values.value(), 0f);
		begun.await();
		assertNotEquals(Thread.currentThread(), on.get());
		assertNotEquals(Looper.getMainLooper().getThread(), on.get());
		release.countDown();
		told.acquire();
		assertEquals(7f, values.value(), 0f);
		assertEquals(1, values.count());
		assertEquals(1, calls.get());
		beside.shutdown();
	}

	// A stranger's shader may ask many names, and every restart of the
	// sources asks anew while a service hangs.
	@Test
	public void gettersThatHangTakeFewThreads()
			throws InterruptedException {
		var pool = AndroidValues.beside();
		var release = new CountDownLatch(1);
		var calls = new AtomicInteger();
		var asked = new ArrayList<AndroidValues>();
		for (int i = 0; i < 40; ++i) {
			var values = new AndroidValues(() -> {
				calls.incrementAndGet();
				try {
					release.await();
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
				return 1;
			}, changed, pool);
			values.ask();
			asked.add(values);
		}
		assertTrue("" + pool.getPoolSize(), pool.getPoolSize() <= 2);
		for (var values : asked) {
			values.stop();
		}
		release.countDown();
		pool.shutdown();
		assertTrue(pool.awaitTermination(1, TimeUnit.MINUTES));
		// Those that waited are not asked once nobody reads them.
		assertTrue("" + calls.get(), calls.get() <= 2);
	}

	@Test
	public void whatAGetterThrowsOrAnswersBadlyIsNotThere() {
		for (AndroidValues.Getter getter : new AndroidValues.Getter[]{
				() -> {
					throw new SecurityException("refused");
				},
				() -> {
					throw new IllegalArgumentException();
				},
				() -> {
					throw new NullPointerException();
				},
				() -> {
					throw new NoSuchMethodError();
				},
				() -> Float.NaN,
				() -> Float.POSITIVE_INFINITY}) {
			var values = new AndroidValues(getter, changed, here);
			values.ask();
			assertEquals(-1, values.count());
			assertEquals(0f, values.value(), 0f);
		}
		assertEquals(6, told.availablePermits());
	}

	@Test
	public void toldOnlyWhenItChanges() {
		var answer = new float[]{1};
		var values = new AndroidValues(() -> answer[0], changed, here);
		values.ask();
		values.ask();
		answer[0] = 2;
		values.ask();
		assertEquals(2, told.availablePermits());
		values.stop();
		answer[0] = 3;
		values.ask();
		assertEquals(2f, values.value(), 0f);
	}

	@Test
	@Config(sdk = 35)
	public void everyListedGetterIsWrittenOut() {
		for (String name : AndroidName.getters()) {
			assertNotNull(name, AndroidValues.getter(context, name, 3));
		}
		assertEquals(null, AndroidValues.getter(context,
				"clipboard.getPrimaryClip", 0));
	}

	@Test
	@Config(sdk = {23, 35})
	public void everyListedGetterAnswersOrIsNotThere()
			throws InterruptedException {
		for (String name : AndroidName.names()) {
			var asks = AndroidName.of(name);
			if (asks.getter() == null) {
				continue;
			}
			var values = new AndroidValues(context, asks, changed);
			if (values.count() == 0) {
				values.ask();
				told.acquire();
			}
			assertNotEquals(name, 0, values.count());
			values.stop();
			told.drainPermits();
		}
	}

	@Test
	@Config(sdk = {23, 35})
	public void whatNobodyBuiltIn() throws InterruptedException {
		var values = ask("keyguard.isKeyguardLocked()");
		told.acquire();
		assertEquals(0f, values.value(), 0f);
		shadowOf((KeyguardManager) context.getSystemService(
				Context.KEYGUARD_SERVICE)).setKeyguardLocked(true);
		values.ask();
		told.acquire();
		assertEquals(1f, values.value(), 0f);
		values.stop();
	}

	@Test
	@Config(sdk = {23, 35})
	public void oneNumberOfAMessage() {
		context.sendStickyBroadcast(battery().putExtra("level", 70)
				.putExtra("present", true)
				.putExtra("technology", "Li-ion"));
		idle();
		var level = ask(BATTERY + "level");
		var present = ask(BATTERY + "present");
		var voltage = ask(BATTERY + "voltage");
		assertEquals(70f, level.value(), 0f);
		assertEquals(1f, present.value(), 0f);
		assertEquals(-1, voltage.count());
		context.sendStickyBroadcast(battery().putExtra("level", "full"));
		idle();
		assertEquals(-1, level.count());
		context.sendStickyBroadcast(battery().putExtra("level", (String) null));
		idle();
		assertEquals(-1, level.count());
		context.sendStickyBroadcast(battery().putExtra("level", 3));
		idle();
		assertEquals(3f, level.value(), 0f);
		level.stop();
		context.sendStickyBroadcast(battery().putExtra("level", 9));
		idle();
		assertEquals(3f, level.value(), 0f);
		present.stop();
		voltage.stop();
	}

	private AndroidValues ask(String name) {
		var values = new AndroidValues(context, AndroidName.of(name), changed);
		values.ask();
		return values;
	}

	private static Intent battery() {
		return new Intent(Intent.ACTION_BATTERY_CHANGED);
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
