package de.markusfisch.android.shadereditor.activity.managers;

import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.snackbar.Snackbar;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer.Loss;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SoundSign;

/**
 * Whether the shader that runs is heard: the switch in the bar, for one with
 * a sound that this device can make, and beside the keys while it is heard.
 * Each shader starts silent, and so does one that was out of sight. What
 * else silences it is said, with the way back. Main thread, but for
 * {@link #onSilenced}.
 */
final class SoundSwitch implements ShaderViewManager.SoundListener {
	/** What a turn keeps; the end of the process does not. */
	public static final class State extends ViewModel {
		// What runs, equal for the edits and the other files of a shader.
		@Nullable
		private Object picture;
		private boolean has;
		private boolean on;
		// What took the sound and is not said yet.
		@Nullable
		private volatile Loss loss;
	}

	private final AppCompatActivity activity;
	private final ShaderViewManager shaders;
	private final FullScreen fullScreen;
	private final AudioManager audio;
	private final SoundSign inBar;
	private final SoundSign inKeys;
	private final View picture;
	private final State state;
	private final Handler main = new Handler(Looper.getMainLooper());
	@Nullable
	private Snackbar said;
	private boolean turned;
	// Before the first plan of a screen nothing ran on it yet.
	private boolean ran;
	// The action of the picture, while it is alone, and what it says.
	private int action;
	@StringRes
	private int acts;

	SoundSwitch(@NonNull AppCompatActivity activity,
			@NonNull ShaderViewManager shaders,
			@NonNull FullScreen fullScreen) {
		this.activity = activity;
		this.shaders = shaders;
		this.fullScreen = fullScreen;
		audio = activity.getSystemService(AudioManager.class);
		inBar = activity.findViewById(R.id.bar_sound);
		inKeys = activity.findViewById(R.id.tool_sound);
		picture = activity.findViewById(R.id.preview);
		state = new ViewModelProvider(activity).get(State.class);
		// Also before anything sounds.
		activity.setVolumeControlStream(AudioManager.STREAM_MUSIC);
		inBar.setOnClickListener(v -> set(!state.on));
		inKeys.setOnClickListener(v -> set(!state.on));
		shaders.setSoundListener(this);
		// The engine of a screen made again is a new one.
		shaders.setAudible(state.on);
		main.post(this::tellLoss);
		update();
	}

	private void set(boolean on) {
		state.loss = null;
		state.on = on;
		shaders.setAudible(on);
		if (said != null) {
			Message.dismiss(said);
			said = null;
		}
		update();
		if (on && audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
			audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
					AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI);
			said = say(R.string.sound_volume_zero);
			said.show();
		}
	}

	@NonNull
	private Snackbar say(@StringRes int text) {
		return Message.make(activity, activity.getText(text),
				Snackbar.LENGTH_LONG);
	}

	@Override
	public void onPlan(@Nullable Object picture) {
		ran |= picture != null;
		if (ran && picture != state.picture) {
			state.picture = picture;
			state.has = false;
			set(false);
		}
	}

	@Override
	public void onSound(boolean has) {
		state.has = has;
		if (!has) {
			set(false);
		} else {
			update();
		}
	}

	// Kept, not posted alone: a turn may come before it is said.
	@Override
	public void onSilenced(@NonNull Loss why) {
		// Out of sight: leave() says what that means.
		if (why != Loss.GONE) {
			state.loss = why;
			main.post(this::tellLoss);
		}
	}

	private void tellLoss() {
		Loss why = state.loss;
		if (why == null || turned) {
			return;
		}
		set(false);
		said = say(switch (why) {
			case APP -> R.string.sound_off_app;
			case HEADPHONES -> R.string.sound_off_headphones;
			default -> R.string.sound_off_failed;
		});
		Message.hold(said.setAction(R.string.turn_on, v -> set(true)));
	}

	/** The screen goes out of sight, or is made again where it turns. */
	void leave(boolean turns) {
		turned = turns;
		if (!turns && state.on) {
			set(false);
		}
	}

	/** Show what holds now, as when a picture or Full screen came or went. */
	void update() {
		boolean there = state.has && shaders.showsPicture();
		show(inBar, there);
		show(inKeys, there && state.on);
		inBar.setChecked(state.on);
		inKeys.setChecked(state.on);
		describe(!there || !fullScreen.isActive() ? 0
				: state.on ? R.string.sound_turn_off
				: R.string.sound_turn_on);
	}

	private static void show(@NonNull View view, boolean shown) {
		view.setVisibility(shown ? View.VISIBLE : View.GONE);
	}

	// A screen reader reaches the bar only once it is called.
	private void describe(@StringRes int acts) {
		if (acts == this.acts) {
			return;
		}
		if (this.acts != 0) {
			ViewCompat.removeAccessibilityAction(picture, action);
		}
		this.acts = acts;
		if (acts != 0) {
			action = ViewCompat.addAccessibilityAction(picture,
					activity.getText(acts), (v, args) -> {
						set(!state.on);
						return true;
					});
		}
	}
}
