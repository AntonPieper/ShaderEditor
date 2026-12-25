package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.content.Intent;
import android.media.AudioManager;
import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAudioManager;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.hardware.SoundPlayer.Loss;

// What Android says takes the sound, and what is told of it.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35})
public class LoudspeakerTest {
	private final List<Loss> lost = new ArrayList<>();
	private final ShadowAudioManager audio = Shadows.shadowOf(
			RuntimeEnvironment.getApplication().getSystemService(
					AudioManager.class));
	private final Loudspeaker loudspeaker = new Loudspeaker(
			RuntimeEnvironment.getApplication());

	// A call has it, or an app that shares it with none.
	@Test
	public void whereAnotherAppKeepsTheSoundItIsNamed() {
		audio.setNextFocusRequestResponse(
				AudioManager.AUDIOFOCUS_REQUEST_FAILED);
		assertNull(loudspeaker.open(lost::add));
		assertEquals(List.of(Loss.APP), lost);
	}

	// For a moment, as for a call, or for good; not where both may sound.
	@Test
	public void anotherAppAndHeadphonesAreToldApart() {
		// As the manifest of androidx.core gives it before Android 13.
		var app = RuntimeEnvironment.getApplication();
		Shadows.shadowOf(app).grantPermissions(app.getPackageName() +
				".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION");
		var speaker = loudspeaker.open(lost::add);
		assertNotNull(speaker);
		var focus = audio.getLastAudioFocusRequest().listener;
		focus.onAudioFocusChange(
				AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK);
		focus.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN);
		assertEquals(List.of(), lost);
		focus.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		focus.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS);
		unplug();
		assertEquals(List.of(Loss.APP, Loss.APP, Loss.HEADPHONES), lost);
		speaker.close();
		unplug();
		assertEquals(3, lost.size());
	}

	private static void unplug() {
		RuntimeEnvironment.getApplication().sendBroadcast(new Intent(
				AudioManager.ACTION_AUDIO_BECOMING_NOISY));
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}
}
