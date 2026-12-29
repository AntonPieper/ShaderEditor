package de.markusfisch.android.shadereditor.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Field;
import java.time.Duration;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.RateEvents;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.Frame;

// The rate under the shader's name changes about every second: a screen
// reader on the name is not told of each.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w411dp-h923dp-port-420dpi")
public class RateIsQuietTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void theRateUnderTheNameIsNotSpoken() throws Exception {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		Field field = MainActivity.class.getDeclaredField("frame");
		field.setAccessible(true);
		var frame = (Frame) field.get(screen.get());
		View names = screen.get().findViewById(R.id.bar_names);
		TextView line = screen.get().findViewById(R.id.bar_line);
		Screens.built(screen);
		rate(frame, "58 fps");
		assertEquals("58 fps", line.getText().toString());
		var events = RateEvents.of(line);
		// Unfocused it is told, so that what is read later is not old.
		assertTrue(events.told(line));
		assertTrue(names.performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
		// Robolectric leaves the window of SDK 23 gone, and every layout,
		// whenever it comes, takes the focus off such a window. A reader
		// stays: it is there again as each text is set.
		line.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start,
					int count, int after) {
				focus(names);
			}

			@Override
			public void onTextChanged(CharSequence s, int start,
					int before, int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
			}
		});
		events.count = 0;
		for (int i = 0; i < 5; ++i) {
			rate(frame, (50 + i) + " fps");
		}
		assertEquals("54 fps", line.getText().toString());
		assertEquals(0, events.count);
		focus(names);
		assertFalse(events.told(line));
		// What is not the rate is told.
		frame.showNotice("Saved", 60_000);
		assertEquals("Saved", line.getText().toString());
		assertTrue(events.told(line));
	}

	private static void focus(View view) {
		view.performAccessibilityAction(
				AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
	}

	private static void rate(Frame frame, String rate) {
		frame.setFrameRate(rate);
		ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(1));
	}
}
