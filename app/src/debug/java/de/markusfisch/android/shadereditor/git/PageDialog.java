package de.markusfisch.android.shadereditor.git;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AppCompatDialog;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import de.markusfisch.android.shadereditor.R;

/** A page of Git over the whole screen. */
@RequiresApi(26)
final class PageDialog extends AppCompatDialog {
	PageDialog(Activity activity) {
		super(activity, R.style.Theme_ShaderEditor_GitPage);
		setContentView(R.layout.git_page);
		Window window = getWindow();
		if (window != null) {
			window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.MATCH_PARENT);
			WindowCompat.setDecorFitsSystemWindows(window, false);
			ViewCompat.setOnApplyWindowInsetsListener(
					findViewById(R.id.git_page), (view, insets) -> {
						Insets bars = insets.getInsets(
								WindowInsetsCompat.Type.systemBars() |
										WindowInsetsCompat.Type
												.displayCutout());
						view.setPadding(bars.left, bars.top, bars.right,
								bars.bottom);
						return WindowInsetsCompat.CONSUMED;
					});
		}
	}

	void back(Runnable then) {
		findViewById(R.id.git_back).setOnClickListener(v -> then.run());
	}

	void title(@NonNull CharSequence title, @NonNull CharSequence below) {
		setTitle(title);
		((TextView) findViewById(R.id.git_page_title)).setText(title);
		((TextView) findViewById(R.id.git_page_subtitle)).setText(below);
	}

	void note(@Nullable CharSequence text) {
		TextView note = note();
		note.setText(text);
		note.setVisibility(text != null ? View.VISIBLE : View.GONE);
	}

	TextView note() {
		return findViewById(R.id.git_page_note);
	}

	ListView list() {
		return findViewById(R.id.git_page_list);
	}

	Button action() {
		return findViewById(R.id.git_page_action);
	}
}
