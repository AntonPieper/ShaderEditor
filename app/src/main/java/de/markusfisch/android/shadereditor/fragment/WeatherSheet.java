package de.markusfisch.android.shadereditor.fragment;

import android.Manifest;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.StrictMode;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.view.ViewCompat;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.FragmentActivity;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.weather.PhonePlace;
import de.markusfisch.android.shadereditor.weather.Town;
import de.markusfisch.android.shadereditor.weather.WeatherKeeper;
import de.markusfisch.android.shadereditor.widget.NewSheet;

/** Sets the place whose weather shaders read, or none: a tap chooses. */
public final class WeatherSheet extends BottomSheetDialogFragment {
	private static final String TAG = "WeatherSheet";
	// Of what is typed, only what stands this long is sent.
	private static final long PAUSE_MS = 300;
	// Open-Meteo finds nothing by one letter.
	private static final int LEAST = 2;

	// More than one: the newest does not wait for one that hangs.
	private static final ExecutorService searches =
			Executors.newCachedThreadPool();

	private final Handler main = new Handler(Looper.getMainLooper());
	private WeatherKeeper keeper;
	private NestedScrollView scroll;
	private Runnable unwatch;
	private View place;
	private View phone;
	private View off;
	private View field;
	private TextView status;
	private LinearLayout towns;
	// What is typed, without spaces around it.
	private String typed = "";
	private final ActivityResultLauncher<String> permission =
			registerForActivityResult(
					new ActivityResultContracts.RequestPermission(),
					allowed -> {
						if (allowed && PhonePlace.isOn(requireContext())) {
							choosePhone();
						} else {
							show(List.of(), R.string.weather_phone_refused);
						}
					});

	/** Opens it over the screen of context. */
	public static void show(@NonNull Context context) {
		Context at = context;
		while (!(at instanceof FragmentActivity) &&
				at instanceof ContextWrapper wrapper) {
			at = wrapper.getBaseContext();
		}
		if (at instanceof FragmentActivity activity) {
			var fragments = activity.getSupportFragmentManager();
			if (!fragments.isStateSaved() &&
					fragments.findFragmentByTag(TAG) == null) {
				new WeatherSheet().showNow(fragments, TAG);
			}
		}
	}

	@Override
	public void onStart() {
		super.onStart();
		if (getDialog() instanceof BottomSheetDialog dialog) {
			BottomSheetBehavior<?> behavior = dialog.getBehavior();
			behavior.setSkipCollapsed(true);
			behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
			NewSheet.keyboard(dialog, false);
		}
	}

	@NonNull
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container, @Nullable Bundle state) {
		// Nothing opens it where there is none.
		keeper = Objects.requireNonNull(WeatherKeeper.get(requireContext()));
		View view = inflater.inflate(R.layout.sheet_weather, container, false);
		scroll = (NestedScrollView) view;
		place = view.findViewById(R.id.weather_place);
		field = view.findViewById(R.id.weather_town_layout);
		status = view.findViewById(R.id.weather_status);
		towns = view.findViewById(R.id.weather_towns);
		TextView note = view.findViewById(R.id.weather_note);
		note.setMovementMethod(LinkMovementMethod.getInstance());
		ViewCompat.enableAccessibleClickableSpanSupport(note);

		mark(place, true);
		ViewCompat.setScreenReaderFocusable(place, true);
		phone = view.findViewById(R.id.weather_phone);
		fill(phone, Town.PHONE);
		// Also where it is set: what was refused since is asked for again.
		phone.setOnClickListener(v -> permission.launch(
				Manifest.permission.ACCESS_COARSE_LOCATION));
		off = view.findViewById(R.id.weather_off);
		off.setOnClickListener(v -> choose(null));

		TextView town = view.findViewById(R.id.weather_town);
		// A turn puts back what was typed, which searches again.
		town.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start,
					int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				type(s.toString().trim());
			}
		});
		type("");
		// Back after the process ended, it is here before the file is read.
		unwatch = keeper.watch(() -> view.post(this::showSet));
		return view;
	}

	@Override
	public void onDestroyView() {
		unwatch.run();
		main.removeCallbacksAndMessages(null);
		super.onDestroyView();
	}

	private void showSet() {
		Town set = keeper.town();
		boolean follows = set != null && set.isPhone();
		if (set != null) {
			fill(place, set);
		}
		place.setVisibility(set != null && !follows && typed.isEmpty()
				? View.VISIBLE : View.GONE);
		mark(phone, follows);
		phone.setVisibility(typed.isEmpty() ? View.VISIBLE : View.GONE);
		off.setVisibility(set != null ? View.VISIBLE : View.GONE);
	}

	private void type(@NonNull String text) {
		boolean same = text.equals(typed);
		typed = text;
		showSet();
		if (same) {
			return;
		}
		main.removeCallbacksAndMessages(null);
		if (text.length() < LEAST) {
			show(List.of(), 0);
		} else {
			// What was found stays until then, so that nothing jumps.
			main.postDelayed(() -> search(text), PAUSE_MS);
		}
	}

	private void search(@NonNull String text) {
		String language = Locale.getDefault().getLanguage();
		searches.execute(() -> {
			List<Town> found = null;
			try {
				found = keeper.search(text, language);
			} catch (IOException e) {
				// Said below.
			}
			List<Town> answer = found;
			main.post(() -> {
				if (getView() == null || !text.equals(typed)) {
					return;
				} else if (answer == null) {
					show(List.of(), R.string.weather_search_failed);
				} else {
					show(answer, answer.isEmpty()
							? R.string.weather_no_town : 0);
				}
			});
		});
	}

	private void show(@NonNull List<Town> found, @StringRes int said) {
		status.setVisibility(said != 0 ? View.VISIBLE : View.GONE);
		status.setText(said != 0 ? getString(said) : "");
		towns.removeAllViews();
		var names = new ArrayList<String>();
		for (Town town : found) {
			View row = getLayoutInflater().inflate(R.layout.row_town, towns,
					false);
			fill(row, town);
			row.setOnClickListener(v -> choose(town));
			towns.addView(row);
			names.add(town.name());
		}
		if (!names.isEmpty()) {
			towns.announceForAccessibility(String.join(", ", names));
		}
		if (!typed.isEmpty()) {
			// Above the keyboard there is room for little more than these.
			scroll.post(() -> scroll.smoothScrollTo(0, field.getTop()));
		}
	}

	/** What town is called: the phone's place has no name of its own. */
	@NonNull
	static String name(@NonNull Context context, @NonNull Town town) {
		return town.isPhone() ? context.getString(R.string.weather_phone)
				: town.name();
	}

	// As the one that is set.
	private void mark(@NonNull View row, boolean set) {
		TextView name = row.findViewById(R.id.town_name);
		name.setTypeface(null, set ? Typeface.BOLD : Typeface.NORMAL);
		row.findViewById(R.id.town_set).setVisibility(
				set ? View.VISIBLE : View.GONE);
		ViewCompat.setStateDescription(row,
				set ? getString(R.string.state_on) : null);
	}

	private static void fill(@NonNull View row, @NonNull Town town) {
		((TextView) row.findViewById(R.id.town_name)).setText(
				name(row.getContext(), town));
		TextView region = row.findViewById(R.id.town_region);
		region.setText(town.region());
		region.setVisibility(town.region().isEmpty()
				? View.GONE : View.VISIBLE);
	}

	private void choosePhone() {
		Town set = keeper.town();
		if (set != null && set.isPhone()) {
			// What is known of it goes on until it is found anew.
			keeper.tryAgain();
			dismiss();
		} else {
			choose(Town.PHONE);
		}
	}

	private void choose(@Nullable Town town) {
		// Turned off, its file is deleted here, before the process can end.
		var policy = StrictMode.allowThreadDiskWrites();
		try {
			keeper.setTown(town);
		} finally {
			StrictMode.setThreadPolicy(policy);
		}
		dismiss();
	}
}
