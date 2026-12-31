package de.markusfisch.android.shadereditor.adapter;

import android.content.Context;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Filter;
import android.widget.Filterable;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ListWords;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.opengl.UniformDef;
import de.markusfisch.android.shadereditor.opengl.UniformTable;

public class PresetUniformAdapter extends BaseAdapter implements Filterable {
	interface Strings {
		@NonNull
		String get(@StringRes int id);
	}

	// How many rows the lists added here have.
	private static final int ROWS = 32;

	public static final class Uniform {
		public final String type;
		public final String name;

		final String rationale;

		public boolean isSampler() {
			return type.startsWith("sampler");
		}

		private Uniform(String type, String name, String rationale) {
			this.type = type;
			this.name = name;
			this.rationale = rationale;
		}
	}

	private final String uniformFormat;
	private final int typeColor;
	private final List<Uniform> uniforms;
	private final UniformFilter filter = new UniformFilter();

	private List<Uniform> filteredUniforms;

	public PresetUniformAdapter(Context context) {
		uniformFormat = context.getString(R.string.uniform_format);
		typeColor = MaterialColors.getColor(context,
				com.google.android.material.R.attr.colorOnSurfaceVariant, 0);
		uniforms = createUniforms(context::getString);
		filteredUniforms = uniforms;
	}

	@NonNull
	static List<Uniform> createUniforms(@NonNull Strings strings) {
		var uniforms = new ArrayList<Uniform>();
		for (UniformDef uniform : UniformTable.BUILTINS) {
			uniforms.add(new Uniform(
					uniform.getTypeWords(),
					uniform.getDeclarator(),
					strings.get(uniform.getDescription())));
		}
		// What the engine knows by name, but lists and samples.
		for (String word : ListWords.LISTS) {
			uniforms.add(new Uniform("vec4", word + "[" + ROWS + "]",
					strings.get(describes(word))));
		}
		uniforms.add(new Uniform("sampler2D", HostDirective.MICROPHONE,
				strings.get(R.string.docs_microphone)));
		uniforms.add(new Uniform("sampler2D", HostDirective.UNPROCESSED,
				strings.get(R.string.docs_microphone_unprocessed)));
		uniforms.add(new Uniform("sampler2D", HostDirective.PLAYBACK,
				strings.get(R.string.docs_playback)));
		uniforms.add(new Uniform("sampler2D", HostDirective.SOUND,
				strings.get(R.string.docs_sound)));
		Collections.sort(uniforms, (a, b) -> a.name.compareTo(b.name));
		return Collections.unmodifiableList(uniforms);
	}

	/** What is said of a list of ListWords.LISTS. */
	@StringRes
	public static int describes(@NonNull String list) {
		return switch (list) {
			case ListWords.TOUCHES -> R.string.docs_touches;
			case ListWords.NOTIFICATIONS -> R.string.docs_notification_events;
			case "gyroscopeUncalibratedReadings",
					"magneticUncalibratedReadings" ->
					R.string.docs_list_uncalibrated;
			case "cameraBackExposures", "cameraFrontExposures" ->
					R.string.docs_camera_exposures;
			default -> R.string.docs_list;
		};
	}

	@Override
	public Filter getFilter() {
		return filter;
	}

	@Override
	public int getCount() {
		return filteredUniforms.size();
	}

	@Override
	public Uniform getItem(int position) {
		return filteredUniforms.get(position);
	}

	@Override
	public long getItemId(int position) {
		return 0;
	}

	@Override
	public View getView(int position, View convertView, ViewGroup parent) {
		if (convertView == null) {
			convertView = LayoutInflater
					.from(parent.getContext())
					.inflate(R.layout.row_preset, parent, false);
		}

		ViewHolder holder = getViewHolder(convertView);
		Uniform uniform = filteredUniforms.get(position);

		// The name is what the row is about; the type is second.
		// An array's length may take the next line, so that a long name
		// stays whole (a zero width space).
		String declarator = uniform.name.replace("[", "\u200B[");
		SpannableString name = new SpannableString(String.format(
				Locale.US,
				uniformFormat,
				declarator,
				uniform.type));
		int nameEnd = name.toString().indexOf(declarator) +
				declarator.length();
		name.setSpan(new ForegroundColorSpan(typeColor), nameEnd,
				name.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		holder.name.setText(name);
		holder.rationale.setText(uniform.rationale);

		return convertView;
	}

	private ViewHolder getViewHolder(View view) {
		ViewHolder holder;
		if ((holder = (ViewHolder) view.getTag()) == null) {
			holder = new ViewHolder();
			holder.name = view.findViewById(R.id.name);
			holder.name.setTypeface(ShaderEditorApp.preferences.getFont());
			holder.rationale = view.findViewById(R.id.rationale);
			view.setTag(holder);
		}

		return holder;
	}

	private static final class ViewHolder {
		private TextView name;
		private TextView rationale;
	}

	// Those found by their name first, then those found by their
	// description, each in the order given. Case is ignored with the
	// same rules on both sides, whatever the language of the device.
	@NonNull
	static List<Uniform> search(@NonNull List<Uniform> all,
			@Nullable CharSequence query) {
		if (query == null || query.length() == 0) {
			return all;
		}
		String needle = query.toString().toLowerCase(Locale.ROOT);
		var byName = new ArrayList<Uniform>();
		var byDescription = new ArrayList<Uniform>();
		for (Uniform uniform : all) {
			if (uniform.name.toLowerCase(Locale.ROOT).contains(needle)) {
				byName.add(uniform);
			} else if (uniform.rationale.toLowerCase(Locale.ROOT)
					.contains(needle)) {
				byDescription.add(uniform);
			}
		}
		byName.addAll(byDescription);
		return byName;
	}

	private class UniformFilter extends Filter {
		@Override
		protected FilterResults performFiltering(CharSequence constraint) {
			List<Uniform> filtered = search(uniforms, constraint);

			FilterResults results = new FilterResults();
			results.values = filtered;
			results.count = filtered.size();

			return results;
		}

		@Override
		@SuppressWarnings("unchecked")
		protected void publishResults(CharSequence constraint,
				FilterResults results) {
			filteredUniforms = (List<Uniform>) results.values;
		}
	}
}
