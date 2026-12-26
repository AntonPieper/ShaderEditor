package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.text.Layout;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;

/** What the pages of Git say of where one is, whole, on a narrow phone. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35,
		qualifiers = "w320dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PageHeadTest {
	private static final int WIDTH = 640;
	private static final int HEIGHT = 1280;
	private static final String FILE = "Kaleidoscope, Smoke: stripes.frag";
	private static final String SINCE =
			"changed since “Warmer sky over the harbour”";
	private static final String MERGE = "Merge pull request #14 from " +
			"AntonPieper/fix/a-much-warmer-sky-over-the-harbour";

	@Rule
	public final Screens screens = new Screens();

	private PageDialog dialog;

	@Test
	public void largeTextShowsTheFileAndWhatItIsSince() {
		page(2, FILE, SINCE);
		whole(R.id.git_page_title, FILE);
		whole(R.id.git_page_subtitle, SINCE);
		inView();
		assertTrue(list() > HEIGHT / 3);
	}

	@Test
	public void largeTextShowsAMergeCommitsTitle() {
		page(2, MERGE, "Anton · today, 10:12");
		whole(R.id.git_page_title, MERGE);
		whole(R.id.git_page_subtitle, "Anton · today, 10:12");
		assertTrue(list() > HEIGHT / 3);
	}

	@Test
	public void normalTextKeepsTheHeadAsLowAsItWas() {
		page(1, "Sun.frag", "changed since “Warmer sky”");
		assertEquals(words().getHeight(), head().getHeight());
		int most = 2 * line(R.id.git_page_title) +
				2 * line(R.id.git_page_subtitle);
		String endless = MERGE.repeat(8);
		dialog.title(endless, endless);
		lay();
		assertEquals(most, head().getHeight());
		whole(R.id.git_page_title, endless);
		whole(R.id.git_page_subtitle, endless);
		assertTrue(head().canScrollVertically(1));
	}

	@Test
	public void theNextTitleStartsAtItsTop() {
		page(2, MERGE.repeat(8), "");
		head().scrollTo(0, 100);
		assertEquals(100, head().getScrollY());
		dialog.title("Commits", "sky");
		assertEquals(0, head().getScrollY());
	}

	// The second line of a known host is its fingerprint.
	@Test
	public void largeTextShowsAllOfASignInsFingerprint() {
		String print = "SHA256:+DiY3wvvV6TuJJhbpZisF/zLDA0zPMSvHdkr4UvCOqU";
		RuntimeEnvironment.setFontScale(2);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		View row = controller.setup().get().getLayoutInflater().inflate(
				R.layout.git_sign_ins_row, null);
		((TextView) row.findViewById(R.id.git_row_title)).setText("github.com");
		((TextView) row.findViewById(R.id.git_row_detail)).setText(print);
		((TextView) row.findViewById(R.id.git_row_action)).setText(
				R.string.git_forget);
		row.measure(View.MeasureSpec.makeMeasureSpec(WIDTH,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
		row.layout(0, 0, WIDTH, row.getMeasuredHeight());
		whole(row.findViewById(R.id.git_row_detail), print);
	}

	private void page(float font, String title, String below) {
		RuntimeEnvironment.setFontScale(font);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		dialog = new PageDialog(controller.setup().get());
		dialog.title(title, below);
		lay();
	}

	private void lay() {
		View page = dialog.findViewById(R.id.git_page);
		page.measure(View.MeasureSpec.makeMeasureSpec(WIDTH,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(HEIGHT,
						View.MeasureSpec.EXACTLY));
		page.layout(0, 0, WIDTH, HEIGHT);
	}

	// All of the text is laid out, none of it behind an ellipsis.
	private void whole(int id, String text) {
		whole((TextView) dialog.findViewById(id), text);
	}

	private static void whole(TextView view, String text) {
		Layout layout = view.getLayout();
		for (int i = 0; i < layout.getLineCount(); ++i) {
			assertEquals(0, layout.getEllipsisCount(i));
		}
		assertEquals(text.length(),
				layout.getLineEnd(layout.getLineCount() - 1));
		assertTrue(view.getHeight() >= layout.getHeight());
	}

	// Nothing of it has to be scrolled to.
	private void inView() {
		assertEquals(words().getHeight(), head().getHeight());
	}

	private ScrollView head() {
		return dialog.findViewById(R.id.git_page_head);
	}

	private View words() {
		return head().getChildAt(0);
	}

	private int line(int id) {
		return ((TextView) dialog.findViewById(id)).getLineHeight();
	}

	private int list() {
		return dialog.list().getHeight();
	}
}
