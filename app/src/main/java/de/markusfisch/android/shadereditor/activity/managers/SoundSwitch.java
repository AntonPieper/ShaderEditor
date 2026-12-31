package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.CompoundButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.snackbar.Snackbar;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.NewSound;
import de.markusfisch.android.shadereditor.hardware.SoundPlayer.Loss;
import de.markusfisch.android.shadereditor.opengl.SongPlace;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.ControlPanel;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.SongRow;
import de.markusfisch.android.shadereditor.widget.SoundChip;
import de.markusfisch.android.shadereditor.widget.SoundSign;

/**
 * Whether the shader that runs is heard: the switch in the bar, for one with
 * a sound that this device can make, the same in the panel of its controls,
 * which takes the bar's place, a row in the sheet, and a sign beside the keys
 * while it is heard.
 * Each shader starts silent, and so does one that was out of sight or
 * covered. A large button offers the sound until somebody turned one on or
 * off, or hid it. What else silences it is said, with the way back. Nothing
 * says it is heard while the volume is 0. Main thread, but for
 * {@link #onSilenced}.
 */
final class SoundSwitch implements ShaderViewManager.SoundListener {
	interface Host {
		/** Whether the shader runs, with nothing wrong. */
		boolean isRunning();

		/** Whether the shader has a sound, for the sheet. */
		void setThere(boolean there);

		/** Has the button. */
		@NonNull
		SoundOffer offer();

		/** Lay out what stands at the foot once the offer is another. */
		void offerChanged();
	}

	/** What a turn keeps; the end of the process does not. */
	public static final class State extends AndroidViewModel {
		// What runs, equal for the edits and the other files of a shader.
		@Nullable
		private Object picture;
		private boolean has;
		private boolean on;
		// The place in a song chosen last, where a film begins.
		@Nullable
		private ProjectPath song;
		private double chosen;
		// What took the sound and is not said yet, or 0.
		@StringRes
		private volatile int loss;
		// The newest screen's, to say it.
		private Runnable tell;
		// Also while nothing sounds, as paused, or no screen is there.
		private final BroadcastReceiver headphones = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				loss = R.string.sound_off_headphones;
				tell.run();
			}
		};

		public State(@NonNull Application app) {
			super(app);
		}

		private void turn(boolean on) {
			if (on == this.on) {
				return;
			}
			this.on = on;
			if (on) {
				ContextCompat.registerReceiver(getApplication(), headphones,
						new IntentFilter(
								AudioManager.ACTION_AUDIO_BECOMING_NOISY),
						ContextCompat.RECEIVER_NOT_EXPORTED);
			} else {
				getApplication().unregisterReceiver(headphones);
			}
		}

		@Override
		protected void onCleared() {
			turn(false);
		}
	}

	private final AppCompatActivity activity;
	private final ShaderViewManager shaders;
	private final FullScreen fullScreen;
	private final AudioManager audio;
	private final SoundChip inBar;
	private final SoundSign inKeys;
	private final ControlPanel panel;
	private final CompoundButton inSheet;
	private final View picture;
	private final Host host;
	private final State state;
	private final Handler main = new Handler(Looper.getMainLooper());
	@Nullable
	private Snackbar said;
	private boolean turned;
	// Before the first plan of a screen nothing ran on it yet.
	private boolean ran;
	private boolean covered;
	// The action of the picture, while it is alone, and what it says.
	private int action;
	@StringRes
	private int acts;

	SoundSwitch(@NonNull AppCompatActivity activity,
			@NonNull ShaderViewManager shaders,
			@NonNull FullScreen fullScreen,
			@NonNull CompoundButton sheetSwitch, @NonNull Host host) {
		this.host = host;
		this.activity = activity;
		this.shaders = shaders;
		this.fullScreen = fullScreen;
		audio = activity.getSystemService(AudioManager.class);
		inBar = activity.findViewById(R.id.bar_sound);
		inKeys = activity.findViewById(R.id.tool_sound);
		panel = activity.findViewById(R.id.control_panel);
		picture = activity.findViewById(R.id.preview);
		state = new ViewModelProvider(activity).get(State.class);
		state.tell = this::tellLoss;
		// Also before anything sounds.
		activity.setVolumeControlStream(AudioManager.STREAM_MUSIC);
		inKeys.setOnClickListener(v -> turn(!isHeard()));
		inSheet = sheetSwitch;
		CompoundButton.OnCheckedChangeListener turns = (button, on) -> {
			if (on != isHeard()) {
				turn(on);
			}
		};
		inBar.setOnCheckedChangeListener(turns);
		panel.setOnSound(turns);
		inSheet.setOnCheckedChangeListener(turns);
		host.offer().setActions(this::takeOffer, () -> {
			ShaderEditorApp.preferences.setSoundKnown();
			update();
		});
		watchVolume();
		shaders.setSoundListener(this);
		// The engine of a screen made again is a new one.
		shaders.setAudible(state.on && state.loss == 0);
		main.post(this::tellLoss);
		update();
	}

	// The keys, or another app, may take it to 0 and back.
	private void watchVolume() {
		var watcher = new ContentObserver(main) {
			@Override
			public void onChange(boolean self) {
				update();
			}
		};
		var resolver = activity.getContentResolver();
		activity.getLifecycle().addObserver(new DefaultLifecycleObserver() {
			@Override
			public void onStart(@NonNull LifecycleOwner owner) {
				resolver.registerContentObserver(
						Settings.System.CONTENT_URI, true, watcher);
				update();
			}

			@Override
			public void onStop(@NonNull LifecycleOwner owner) {
				resolver.unregisterContentObserver(watcher);
			}
		});
	}

	private boolean isHeard() {
		return state.on &&
				audio.getStreamVolume(AudioManager.STREAM_MUSIC) > 0;
	}

	/** Let the song go on from there: a person chose the place. */
	void playFrom(double micros) {
		var song = shaders.song();
		if (song != null) {
			state.song = song.file();
			state.chosen = micros;
			shaders.playSongFrom(micros);
		}
	}

	/** To the place chosen last, else the beginning: a film begins. */
	void toChosen() {
		var song = shaders.song();
		if (song != null) {
			shaders.playSongFrom(chosen(song));
		}
	}

	private double chosen(@NonNull SongPlace song) {
		// The end of a song is its beginning.
		return song.file().equals(state.song) && (song.micros() <= 0 ||
				state.chosen < song.micros()) ? state.chosen : 0;
	}

	/** What a film would have of the song, or null: there is none to say. */
	@Nullable
	String filmSays() {
		var song = shaders.song();
		if (song == null || state.on && !song.filmed()) {
			return null;
		}
		return !state.on ? activity.getString(R.string.share_film_silent)
				: activity.getString(R.string.share_film_from,
						SongRow.time((long) (chosen(song) / 1e6)),
						NewSound.title(song.file().getFileName()));
	}

	// By a person.
	private void turn(boolean on) {
		ShaderEditorApp.preferences.setSoundKnown();
		set(on);
	}

	private void takeOffer() {
		turn(true);
		// In Full screen the bar may be away, and its switch with it.
		if (isHeard() && !inBar.isShown()) {
			said = say(R.string.sound_on);
			Message.hold(said.setAction(R.string.turn_off, v -> turn(false)));
		}
	}

	private void set(boolean on) {
		state.loss = 0;
		state.turn(on);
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
			state.song = null;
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
		state.loss = why == Loss.APP
				? R.string.sound_off_app
				: R.string.sound_off_failed;
		main.post(this::tellLoss);
	}

	private void tellLoss() {
		int why = state.loss;
		if (why == 0 || turned) {
			return;
		}
		boolean was = state.on;
		set(false);
		if (!was) {
			return;
		}
		said = say(why);
		Message.hold(said.setAction(R.string.turn_on, v -> turn(true)));
	}

	/** The screen goes out of sight, or is made again where it turns. */
	void leave(boolean turns) {
		turned = turns;
		if (!turns && state.on) {
			set(false);
		}
	}

	/** The shader is hidden, and rests, or is seen again: then silent. */
	void setCovered(boolean covered) {
		this.covered = covered;
		if (covered) {
			set(false);
		} else {
			update();
		}
	}

	/** Show what holds now, as when a picture or Full screen came or went. */
	void update() {
		boolean there = state.has && !covered && shaders.showsPicture();
		boolean heard = isHeard();
		boolean atZero = state.on && !heard;
		inBar.setWanted(there);
		inKeys.setWanted(there && state.on);
		// Also while there is none, or they would take it for a tap.
		inBar.show(heard, atZero);
		inKeys.setChecked(heard);
		panel.showSound(there, heard, atZero);
		inSheet.setChecked(heard);
		host.setThere(there);
		host.offer().setOffers(there && !state.on && host.isRunning() &&
				!ShaderEditorApp.preferences.isSoundKnown());
		host.offerChanged();
		describe(!there || !fullScreen.isActive() ? 0
				: heard ? R.string.sound_turn_off
				: R.string.sound_turn_on);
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
						turn(!isHeard());
						return true;
					});
		}
	}
}
