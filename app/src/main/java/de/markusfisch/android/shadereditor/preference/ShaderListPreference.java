package de.markusfisch.android.shadereditor.preference;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.AttributeSet;
import android.view.View;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.ListPreference;
import androidx.preference.PreferenceViewHolder;

import de.markusfisch.android.shadereditor.R;

public class ShaderListPreference extends ListPreference {
	@Nullable
	private Bitmap picture;

	public ShaderListPreference(Context context, AttributeSet attrs) {
		super(context, attrs);

		// Never used.
		String[] dummy = {"nix"};
		setEntries(dummy);
		setEntryValues(dummy);
	}

	/** Show the picture of the shader, for a row with a place for it. */
	public void setPicture(@Nullable Bitmap picture) {
		this.picture = picture;
		notifyChanged();
	}

	@Override
	public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
		super.onBindViewHolder(holder);
		ImageView view = (ImageView) holder.findViewById(
				R.id.preference_picture);
		if (view != null) {
			view.setImageBitmap(picture);
			holder.findViewById(android.R.id.widget_frame).setVisibility(
					picture != null ? View.VISIBLE : View.GONE);
		}
	}
}
