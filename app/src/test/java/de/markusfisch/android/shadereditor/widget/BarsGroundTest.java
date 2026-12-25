package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Paint;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimation;

import androidx.annotation.NonNull;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowViewRootImpl;

import java.util.List;

// The grey behind the bars moves as they do, from Android 11 on. The calls
// come as Android makes them: prepare, the insets of the end, start, progress.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, shadows = BarsGroundTest.Root.class)
public class BarsGroundTest {
	@Implements(className = "android.view.ViewRootImpl",
			isInAndroidSdk = false)
	public static class Root extends ShadowViewRootImpl {
		static int top;

		@Implementation
		protected WindowInsets getWindowInsets(boolean force) {
			return insets(top);
		}
	}

	private static final int STATUS = WindowInsets.Type.statusBars();
	private static final int NAVIGATION = WindowInsets.Type.navigationBars();
	private static final int KEYBOARD = WindowInsets.Type.ime();

	private BarsGround ground;

	@Before
	public void attach() {
		Root.top = 0;
		Activity activity = Robolectric.setupActivity(Activity.class);
		ground = new BarsGround(activity, null);
		activity.setContentView(ground);
		ground.measure(View.MeasureSpec.makeMeasureSpec(100,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(400,
						View.MeasureSpec.EXACTLY));
		ground.layout(0, 0, 100, 400);
	}

	@Test
	public void itComesAsTheBarsDo() {
		var show = begin(STATUS | NAVIGATION, 60);
		assertEquals(0, drawn());
		progress(20, show);
		assertEquals(20, drawn());
		progress(45, show);
		assertEquals(45, drawn());
		ground.dispatchWindowInsetsAnimationEnd(show);
		assertEquals(60, drawn());
	}

	@Test
	public void itGoesAsTheBarsDo() {
		stand(60);
		var hide = begin(STATUS, 0);
		assertEquals(60, drawn());
		progress(20, hide);
		assertEquals(20, drawn());
		ground.dispatchWindowInsetsAnimationEnd(hide);
		assertEquals(0, drawn());
	}

	@Test
	public void cancelledOnTheWayItStandsAtTheEnd() {
		var show = begin(STATUS, 60);
		progress(20, show);
		ground.dispatchWindowInsetsAnimationEnd(show);
		assertEquals(60, drawn());
	}

	@Test
	public void cancelledForTheWayBackItStandsAtTheNewEnd() {
		var show = begin(STATUS, 60);
		progress(20, show);
		var hide = prepare(STATUS, 0);
		ground.dispatchWindowInsetsAnimationEnd(show);
		start(hide);
		progress(10, hide);
		assertEquals(10, drawn());
		ground.dispatchWindowInsetsAnimationEnd(hide);
		assertEquals(0, drawn());
	}

	// Whether its end is told or not.
	@Test
	public void cancelledBeforeItStartsItStandsAtTheEnd() {
		var show = prepare(STATUS, 60);
		assertEquals(60, drawn());
		stand(40);
		assertEquals(40, drawn());
		ground.dispatchWindowInsetsAnimationEnd(show);
		assertEquals(40, drawn());
	}

	@Test
	public void itFollowsUntilTheLastOfTwoEnds() {
		var status = begin(STATUS, 60);
		var navigation = begin(NAVIGATION, 60);
		progress(20, status, navigation);
		ground.dispatchWindowInsetsAnimationEnd(navigation);
		progress(30, status);
		assertEquals(30, drawn());
		ground.dispatchWindowInsetsAnimationEnd(status);
		assertEquals(60, drawn());
	}

	@Test
	public void theKeyboardDoesNotMoveIt() {
		stand(60);
		var keyboard = begin(KEYBOARD, 60);
		progress(30, keyboard);
		assertEquals(60, drawn());
		var hide = begin(STATUS, 0);
		ground.dispatchWindowInsetsAnimationEnd(keyboard);
		progress(25, hide);
		assertEquals(25, drawn());
	}

	private static WindowInsets insets(int top) {
		return new WindowInsets.Builder()
				.setInsets(STATUS, Insets.of(0, top, 0, 0))
				.setInsets(WindowInsets.Type.tappableElement(),
						Insets.of(0, 60, 0, 0))
				.build();
	}

	private void stand(int top) {
		Root.top = top;
		ground.dispatchApplyWindowInsets(insets(top));
	}

	private WindowInsetsAnimation prepare(int types, int end) {
		var animation = new WindowInsetsAnimation(types, null, 200);
		ground.dispatchWindowInsetsAnimationPrepare(animation);
		stand(end);
		return animation;
	}

	private void start(WindowInsetsAnimation animation) {
		ground.dispatchWindowInsetsAnimationStart(animation,
				new WindowInsetsAnimation.Bounds(Insets.NONE,
						Insets.of(0, 60, 0, 0)));
	}

	private WindowInsetsAnimation begin(int types, int end) {
		var animation = prepare(types, end);
		start(animation);
		return animation;
	}

	private void progress(int top, WindowInsetsAnimation... running) {
		ground.dispatchWindowInsetsAnimationProgress(insets(top),
				List.of(running));
	}

	// How high the strip at the top is, 0 for none.
	private int drawn() {
		int[] height = {0};
		ground.draw(new Canvas() {
			@Override
			public void drawRect(float left, float top, float right,
					float bottom, @NonNull Paint paint) {
				assertEquals(0, top, 0);
				height[0] = Math.round(bottom);
			}
		});
		return height[0];
	}
}
