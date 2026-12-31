package de.markusfisch.android.shadereditor.hardware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.media.AudioManager;
import android.media.AudioTrack;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAudioManager;
import org.robolectric.shadows.ShadowAudioTrack;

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

	// Android 6 fills all of it, later ones only what gaps ask for.
	@Test
	@Config(sdk = 23)
	public void aPatientOneHoldsFourTimesAsMuchUpToAQuarterOfASecond() {
		int most = loudspeaker.rate() / 4;
		assertPatient(4 * 2052, 2052);
		assertPatient(most, most / 2);
		// As of Bluetooth, on Android 6.
		assertPatient(most, 11152);
		assertPatient(20000, 20000);
	}

	// At once, and not on a track that is closed.
	@Test
	@Config(shadows = Volumes.class)
	public void aLoudspeakerWhoseSoundAnotherAppTakesIsMuted() {
		Volumes.set.clear();
		var speaker = loudspeaker.open(lost::add);
		var focus = audio.getLastAudioFocusRequest().listener;
		focus.onAudioFocusChange(
				AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK);
		assertEquals(List.of(), Volumes.set);
		focus.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		assertEquals(List.of(0f), Volumes.set);
		speaker.close();
		focus.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS);
		assertEquals(List.of(0f), Volumes.set);
	}

	@Implements(AudioTrack.class)
	public static class Volumes extends ShadowAudioTrack {
		static final List<Float> set = new ArrayList<>();

		@Implementation
		protected int setVolume(float gain) {
			set.add(gain);
			return AudioTrack.SUCCESS;
		}
	}

	private void assertPatient(int pairs, int least) {
		ShadowAudioTrack.setMinBufferSize(4 * least);
		assertEquals(least, loudspeaker.open(lost::add).buffer());
		assertEquals(pairs, loudspeaker.patient().open(lost::add).buffer());
	}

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
	public void anotherAppThatTakesTheSoundIsTold() {
		assertNotNull(loudspeaker.open(lost::add));
		var focus = audio.getLastAudioFocusRequest().listener;
		focus.onAudioFocusChange(
				AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK);
		focus.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN);
		assertEquals(List.of(), lost);
		focus.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		focus.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS);
		assertEquals(List.of(Loss.APP, Loss.APP), lost);
	}
}
