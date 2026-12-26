package de.markusfisch.android.shadereditor.git;

import androidx.annotation.RequiresApi;
import androidx.fragment.app.Fragment;

import de.markusfisch.android.shadereditor.activity.AbstractContentActivity;

/** Settings, Git sign-ins. */
@RequiresApi(26)
public final class SignInsActivity extends AbstractContentActivity {
	@Override
	protected Fragment defaultFragment() {
		return new SignInsFragment();
	}
}
