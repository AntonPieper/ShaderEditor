package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.text.InputType;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.preference.ListPreference;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.widget.NumberDialog;

// The text size: the listed ones, one's own, and Other… to type one.
final class TextSizeSetting {
	private static final String FIELD = "text_size_field";
	private static final String OTHER = "other";
	private static final int LEAST = 8;
	private static final int MOST = 40;

	private TextSizeSetting() {
	}

	// Ask with a field on Other…, and keep what was typed; heard also
	// where the field came back after a turn.
	static void listen(@NonNull Fragment screen,
			@NonNull ListPreference setting) {
		var fragments = screen.getParentFragmentManager();
		setting.setOnPreferenceChangeListener((preference, value) -> {
			if (!OTHER.equals(value)) {
				return true;
			}
			NumberDialog.show(fragments, FIELD, R.string.text_size,
					R.string.number_text_size_label, setting.getValue(),
					InputType.TYPE_CLASS_NUMBER, new Rule());
			return false;
		});
		fragments.setFragmentResultListener(FIELD, screen, (key, result) ->
				setting.setValue(result.getString(NumberDialog.VALUE)));
	}

	// The entries of setting with the value it has.
	static void list(@NonNull Context context,
			@NonNull ListPreference setting) {
		var resources = context.getResources();
		var names = resources.getStringArray(R.array.text_size_names);
		var values = resources.getStringArray(R.array.text_size_values);
		List<CharSequence> entries = new ArrayList<>();
		List<CharSequence> sizes = new ArrayList<>(Arrays.asList(values));
		for (int i = 0; i < names.length; ++i) {
			entries.add(names[i] + " · " + values[i]);
		}
		String own = setting.getValue();
		if (own != null && !sizes.contains(own)) {
			entries.add(own);
			sizes.add(own);
		}
		entries.add(context.getString(R.string.number_other));
		sizes.add(OTHER);
		setting.setEntries(entries.toArray(new CharSequence[0]));
		setting.setEntryValues(sizes.toArray(new CharSequence[0]));
	}

	// A whole number of sp.
	record Rule() implements NumberDialog.Rule {
		@NonNull
		@Override
		public NumberDialog.Reading read(@NonNull Context context,
				@NonNull String text) {
			String value = null;
			try {
				var size = new BigDecimal(text);
				if (size.compareTo(BigDecimal.valueOf(LEAST)) >= 0 &&
						size.compareTo(BigDecimal.valueOf(MOST)) <= 0) {
					value = String.valueOf(size.intValueExact());
				}
			} catch (NumberFormatException | ArithmeticException e) {
				// None.
			}
			return new NumberDialog.Reading(value, context.getString(
					R.string.number_range, LEAST, MOST));
		}
	}
}
