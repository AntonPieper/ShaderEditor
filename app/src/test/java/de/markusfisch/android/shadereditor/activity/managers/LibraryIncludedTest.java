package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.LibrarySheet;

// The sheet of a library says which of its files the file reads already.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35},
		qualifiers = "w360dp-h808dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LibraryIncludedTest {
	private static final ProjectPath MAIN = ProjectPath.of("Sun/main.frag");

	@Rule
	public final Screens screens = new Screens();

	private final List<List<String>> chosen = new ArrayList<>();

	private static LibraryAdding.Look look(String folder, String... files) {
		List<LibraryAdding.Include> includes = new ArrayList<>();
		for (String file : files) {
			includes.add(new LibraryAdding.Include(file, List.of()));
		}
		return new LibraryAdding.Look(null, includes, files[0], List.of(),
				null, null, ProjectPath.of("Sun/lib/" + folder), List.of());
	}

	private static Set<String> included(String text, LibraryAdding.Look look) {
		return AddingLibrary.included(new Document(Text.of(text)), MAIN, look);
	}

	@Test
	public void anIncludeLineCountsButNoCommentNorOneBeingTyped() {
		LibraryAdding.Look look = look("sense", "attitude.glsl", "turn.glsl");
		assertEquals(Set.of("attitude.glsl"), included(
				"#include <sense/attitude.glsl>\n" +
				"// #include <sense/turn.glsl>\n" +
				"/* #include <sense/turn.glsl> */\n" +
				"#include <sense/tur\n", look));
		assertEquals(Set.of(), included("#include <sense/\n", look));
	}

	@Test
	public void aPassReadIsIncludedAndItsFunctionsAreNot() {
		LibraryAdding.Look look = look("drag", "drag.glsl", "drag.frag");
		assertEquals(Set.of("drag.frag"), included(
				"#pragma se input \"lib/drag/drag.frag\"\n" +
				"uniform sampler2D drag;\n", look));
		assertEquals(Set.of("drag.glsl"), included(
				"#include <drag/drag.glsl>\n", look));
	}

	private BottomSheetDialog sheet(LibraryAdding.Look look,
			Set<String> included, boolean typing) {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		return LibrarySheet.show(controller.setup().get(), "sense", "",
				"main.frag", look, included, typing, chosen::add, () -> {
				});
	}

	private static List<View> rows(BottomSheetDialog dialog) {
		ViewGroup files = dialog.findViewById(R.id.library_files);
		List<View> rows = new ArrayList<>();
		for (int i = 0; i < files.getChildCount(); ++i) {
			rows.add(files.getChildAt(i));
		}
		return rows;
	}

	@Test
	public void theCodeOfTheCommentStandsInABoxOfItsOwn() {
		BottomSheetDialog dialog = sheet(look("noise", "noise.glsl")
				.saying("Noise. Use `noise`:\n```\nfloat n = noise(uv);\n```"),
				Set.of(), false);
		ViewGroup comment = dialog.findViewById(R.id.library_comment);
		assertEquals(2, comment.getChildCount());
		assertEquals("Noise. Use noise:", ((TextView) comment.getChildAt(0))
				.getText().toString());
		TextView code = (TextView) comment.getChildAt(1);
		assertEquals("float n = noise(uv);", code.getText().toString());
		assertNotNull(code.getBackground());
	}

	@Test
	public void whatIsIncludedHasATickThatIsSaidAndTheRestABox() {
		BottomSheetDialog dialog = sheet(look("sense", "attitude.glsl",
				"turn.glsl"), Set.of("attitude.glsl"), false);
		TextView ticked = (TextView) rows(dialog).get(0);
		CheckBox box = (CheckBox) rows(dialog).get(1);
		assertTrue(!(ticked instanceof CheckBox));
		assertTrue(ticked.getContentDescription().toString(), ticked
				.getContentDescription().toString().endsWith(dialog
						.getContext().getString(R.string.library_file_included)));
		Button add = dialog.findViewById(R.id.library_add);
		assertEquals(dialog.getContext().getString(R.string.library_include),
				add.getText().toString());
		assertEquals(View.VISIBLE, add.getVisibility());
		assertTrue(!add.isEnabled());
		box.setChecked(true);
		assertTrue(add.isEnabled());
		add.performClick();
		assertEquals(List.of(List.of("turn.glsl")), chosen);
	}

	// The words of a tick stand where those of a box do.
	@Test
	public void theWordsOfBothRowsStartAtOnePlace() {
		BottomSheetDialog dialog = sheet(look("sense", "attitude.glsl",
				"turn.glsl"), Set.of("attitude.glsl"), false);
		dialog.getWindow().getDecorView().measure(
				View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(1616, View.MeasureSpec.AT_MOST));
		TextView ticked = (TextView) rows(dialog).get(0);
		TextView box = (TextView) rows(dialog).get(1);
		assertEquals(box.getCompoundPaddingLeft(),
				ticked.getCompoundPaddingLeft());
	}

	@Test
	public void withAllIncludedThereIsNothingButRemoveAndClose() {
		BottomSheetDialog dialog = sheet(look("sense", "attitude.glsl"),
				Set.of("attitude.glsl"), false);
		assertEquals(View.GONE, dialog.findViewById(R.id.library_add)
				.getVisibility());
		assertEquals(View.VISIBLE, dialog.findViewById(R.id.library_remove)
				.getVisibility());
		assertEquals(dialog.getContext().getString(R.string.look_close),
				((Button) dialog.findViewById(R.id.library_cancel)).getText()
						.toString());
	}

	// As adding always did, it takes the line being typed away.
	@Test
	public void anIncludeBeingTypedIsStillTakenAway() {
		BottomSheetDialog dialog = sheet(look("sense", "attitude.glsl"),
				Set.of("attitude.glsl"), true);
		Button add = dialog.findViewById(R.id.library_add);
		assertTrue(add.getVisibility() == View.VISIBLE && add.isEnabled());
		add.performClick();
		assertEquals(List.of(List.of("attitude.glsl")), chosen);
	}

	@Test
	public void aLibraryTheShaderHasNotAsksAsBefore() {
		LibraryAdding.Look look = new LibraryAdding.Look(null, List.of(
				new LibraryAdding.Include("noise.glsl", List.of())),
				"noise.glsl", List.of(), null, null, null, List.of());
		BottomSheetDialog dialog = sheet(look, Set.of(), false);
		assertTrue(((CheckBox) rows(dialog).get(0)).isChecked());
		assertEquals(dialog.getContext().getString(R.string.add_uniform),
				((Button) dialog.findViewById(R.id.library_add)).getText()
						.toString());
	}
}
