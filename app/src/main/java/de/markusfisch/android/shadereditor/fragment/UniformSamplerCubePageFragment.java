package de.markusfisch.android.shadereditor.fragment;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.PopupMenu;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.activity.CubeMapActivity;
import de.markusfisch.android.shadereditor.database.DataRecords;
import de.markusfisch.android.shadereditor.database.DataSource;

public class UniformSamplerCubePageFragment
		extends UniformSampler2dPageFragment {
	@Override
	public void onCreate(Bundle state) {
		super.onCreate(state);
		setSamplerType(AbstractSamplerPropertiesFragment.SAMPLER_CUBE);
	}

	@Override
	protected boolean listsFolder() {
		return false;
	}

	@Override
	protected void addPhoto(@NonNull View button) {
		PopupMenu menu = new PopupMenu(requireContext(), button, Gravity.END);
		menu.inflate(R.menu.photo_cube);
		menu.setForceShowIcon(true);
		menu.setOnMenuItemClickListener(item -> {
			if (item.getItemId() == R.id.photo_six) {
				addTexture();
			} else if (getActivity() instanceof AddUniformActivity activity) {
				activity.startPickPhoto(true);
			}
			return true;
		});
		menu.show();
	}

	@Override
	protected void addTexture() {
		Activity activity = getActivity();
		if (activity == null) {
			return;
		}
		startActivity(new Intent(activity, CubeMapActivity.class));
	}

	@Override
	protected List<DataRecords.TextureInfo> getTextures(DataSource dataSource, String query) {
		// Override the parent method to return cube maps instead of regular textures.
		return dataSource.texture.getSamplerCubeTextures(query);
	}
}