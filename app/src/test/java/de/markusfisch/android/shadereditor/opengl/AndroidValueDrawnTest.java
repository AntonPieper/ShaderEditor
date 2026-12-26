package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;

import de.markusfisch.android.shadereditor.project.Preparation;

// A number Android has a name for, as a uniform (SPEC 3.2.2).
@RunWith(RobolectricTestRunner.class)
public class AndroidValueDrawnTest extends StateFixture {
	private boolean android = true;

	private static Preparation asking(String name) {
		return prepare("main.frag", lines("#pragma se input android \"" +
						name + "\"",
				"uniform float heat;", "uniform int heatCount;",
				"void main() { gl_FragColor = vec4(heat + " +
						"float(heatCount)); }"));
	}

	@NonNull
	@Override
	EngineHost host() {
		var context = RuntimeEnvironment.getApplication();
		shadowOf(context).grantPermissions(context.getPackageName() +
				".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION");
		return new EngineHost() {
			@NonNull
			@Override
			public Context context() {
				return context;
			}

			@Override
			public boolean hasAndroid() {
				return android;
			}

			@Override
			public boolean onPermissionNeeded(@NonNull String permission,
					@NonNull Runnable granted, @NonNull Runnable denied) {
				return false;
			}

			@Override
			public boolean onNotificationAccessNeeded() {
				return false;
			}

			@Override
			public LifecycleOwner cameraOwner() {
				return null;
			}

			@Override
			public long nanoTime() {
				return now;
			}
		};
	}

	@Test
	public void aMessageFillsTheUniform() {
		var context = RuntimeEnvironment.getApplication();
		engine = engine();
		context.sendStickyBroadcast(new Intent(Intent.ACTION_BATTERY_CHANGED)
				.putExtra("temperature", 287));
		show(asking("android.intent.action.BATTERY_CHANGED temperature"), 1);
		assertEquals(287f, value("heat"), 0f);
		assertEquals(1f, value("heatCount"), 0f);
		context.sendStickyBroadcast(new Intent(Intent.ACTION_BATTERY_CHANGED)
				.putExtra("temperature", 300));
		shadowOf(Looper.getMainLooper()).idle();
		frame();
		assertEquals(300f, value("heat"), 0f);
	}

	@Test
	@Config(sdk = 23)
	public void whatThePhoneLacksIsMinusOneAndSaidAtTheLine() {
		engine = engine();
		show(asking("power.getCurrentThermalStatus()"), 1);
		assertEquals(0f, value("heat"), 0f);
		assertEquals(-1f, value("heatCount"), 0f);
		assertEquals(List.of("main.frag:1 This phone does not give " +
				"power.getCurrentThermalStatus(), so heatCount is -1"),
				said("power.getCurrentThermalStatus()"));
	}

	@Test
	public void aPageSaysItIsNotThere() {
		android = false;
		engine = engine();
		show(asking("keyguard.isKeyguardLocked()"), 1);
		assertEquals(-1f, value("heatCount"), 0f);
		assertEquals(List.of("main.frag:1 keyguard.isKeyguardLocked() is a " +
				"value of Android, which is not there here, so heatCount " +
				"is -1"), said("keyguard.isKeyguardLocked()"));
	}

	private List<String> said(String name) {
		var fake = new FakeEngine(new FakeGlDevice(), asking(name),
				TargetFormats.of(3, ""), List.of(), host());
		return fake.sources.withWarnings(List.of()).stream()
				.map(d -> d.file() + ":" + d.line() + " " + d.message())
				.toList();
	}
}
