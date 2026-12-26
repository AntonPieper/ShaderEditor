package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.text.Layout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;

// A dialog cuts its title after two lines, so what is asked must fit them on
// a small phone at twice the font. A name, however long, goes in the text.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class DialogTitlesTest {
	@Rule
	public final Screens screens = new Screens();

	private static final int[] TITLES = {
			R.string.git_sign_in_title,
			R.string.git_where_title,
			R.string.git_clone_title,
			R.string.git_branch_new,
			R.string.git_no_change_to,
			R.string.git_no_merge_of,
			R.string.git_branch_delete_title,
			R.string.git_abort_ask,
			R.string.git_key_title,
			R.string.git_no_push_title,
			R.string.git_no_access_title,
			R.string.git_delete_key_title,
			R.string.git_overwrite_ask,
			R.string.git_held_title,
			R.string.git_cloning,
			R.string.git_sign_out_title,
			R.string.git_host_unknown,
			R.string.git_host_changed,
	};

	@Test
	public void everyTitleIsWholeAtTwiceTheFont() {
		List<String> cut = new ArrayList<>();
		for (String language : new String[]{
				"en", "de", "ru", "uk", "zh-rCN", "zh-rTW"}) {
			RuntimeEnvironment.setQualifiers(language + "-w320dp-h640dp");
			RuntimeEnvironment.setFontScale(2f);
			AppCompatActivity activity = screens
					.build(AppCompatActivity.class).get();
			activity.setTheme(R.style.Theme_ShaderEditor);
			for (int id : TITLES) {
				// A name, where the title still takes one.
				String title = activity.getString(id,
						"antonpieper/pocket-shaders");
				if (!whole(activity, title)) {
					cut.add(language + ": " + title);
				}
			}
		}
		assertEquals(List.of(), cut);
	}

	private static boolean whole(AppCompatActivity activity, String title) {
		AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
				.setTitle(title)
				.setNegativeButton(android.R.string.cancel, null)
				.show();
		shadowOf(Looper.getMainLooper()).idle();
		TextView view = dialog.findViewById(androidx.appcompat.R.id.alertTitle);
		Layout layout = view.getLayout();
		boolean whole = layout.getLineCount() <= view.getMaxLines();
		for (int i = 0; i < layout.getLineCount(); ++i) {
			whole &= layout.getEllipsisCount(i) == 0;
		}
		dialog.dismiss();
		return whole;
	}
}
