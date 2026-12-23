package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

// Keys in use, rows of 100 px in a list of 450.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, application = Application.class)
public class KeptFocusLayoutTest {
	private static class Rows extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
		private final List<Long> ids = new ArrayList<>();

		private Rows() {
			setHasStableIds(true);
			for (long i = 0; i < 50; ++i) {
				ids.add(i);
			}
		}

		@NonNull
		@Override
		public RecyclerView.ViewHolder onCreateViewHolder(
				@NonNull ViewGroup parent, int type) {
			View row = new View(parent.getContext());
			row.setFocusable(true);
			row.setLayoutParams(new RecyclerView.LayoutParams(
					ViewGroup.LayoutParams.MATCH_PARENT, 100));
			return new RecyclerView.ViewHolder(row) {
			};
		}

		@Override
		public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder,
				int position) {
		}

		@Override
		public int getItemCount() {
			return ids.size();
		}

		@Override
		public long getItemId(int position) {
			return ids.get(position);
		}
	}

	private ActivityController<Activity> screen;
	private RecyclerView list;
	private KeptFocusLayout layout;
	private View path;
	private Rows rows;

	@Before
	public void start() {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		screen = Robolectric.buildActivity(Activity.class).setup();
		make();
	}

	@After
	public void end() {
		screen.pause().stop().destroy();
	}

	// As a screen made again has it: another view, the same rows.
	private void make() {
		list = new RecyclerView(screen.get());
		list.setItemAnimator(null);
		layout = new KeptFocusLayout(list);
		list.setLayoutManager(layout);
		rows = new Rows();
		list.setAdapter(rows);
		FrameLayout root = new FrameLayout(screen.get());
		path = new View(screen.get());
		path.setFocusable(true);
		root.addView(path, 10, 10);
		root.addView(list);
		screen.get().setContentView(root);
		lay(450);
	}

	private void lay(int height) {
		list.measure(View.MeasureSpec.makeMeasureSpec(300,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				height, View.MeasureSpec.EXACTLY));
		list.layout(0, 0, 300, height);
	}

	private void changed() {
		rows.notifyDataSetChanged();
		lay(list.getHeight());
	}

	private void focus(int position) {
		layout.scrollToPositionWithOffset(position - 2, -20);
		lay(450);
		assertTrue(layout.findViewByPosition(position).requestFocus());
		assertFocus(position, 180);
	}

	private void assertFocus(long id, int top) {
		View row = layout.getFocusedChild();
		assertEquals(id, row == null ? -1 : list.getChildItemId(row));
		assertEquals(top, row.getTop());
	}

	@Test
	public void aPlacePutBackHasItsRowAndItsFocus() {
		focus(20);
		Parcelable place = layout.onSaveInstanceState();
		make();
		assertTrue(list.requestFocus());
		layout.onRestoreInstanceState(place);
		// Listed once more before the layout.
		layout.follow(layout.getFocusedChild());
		changed();
		assertFocus(20, 180);
	}

	@Test
	public void inAShorterWindowThePlaceMovesToTheRow() {
		focus(20);
		Parcelable place = layout.onSaveInstanceState();
		make();
		assertTrue(list.requestFocus());
		layout.onRestoreInstanceState(place);
		lay(150);
		assertFocus(20, 50);
	}

	@Test
	public void aRowGoneMeanwhileGivesItToTheNearest() {
		focus(20);
		Parcelable place = layout.onSaveInstanceState();
		make();
		assertTrue(list.requestFocus());
		rows.ids.remove(20L);
		layout.onRestoreInstanceState(place);
		changed();
		assertFocus(21, 180);
	}

	@Test
	public void aPlaceThatComesLateTakesNoFocusFromElsewhere() {
		focus(20);
		Parcelable place = layout.onSaveInstanceState();
		make();
		assertTrue(path.requestFocus());
		layout.onRestoreInstanceState(place);
		changed();
		assertEquals(180, layout.findViewByPosition(20).getTop());
		assertTrue(path.isFocused());
		// Nor from the row gone to since.
		assertTrue(layout.findViewByPosition(18).requestFocus());
		assertTrue(list.findFocus().focusSearch(View.FOCUS_DOWN)
				.requestFocus());
		changed();
		assertTrue(layout.findViewByPosition(19).isFocused());
	}

	// As after Show more, which stood where the first new row stands.
	@Test
	public void theRowThatComesInItsPlaceIsWhollyInSight() {
		layout.scrollToPositionWithOffset(20, 400);
		lay(450);
		assertTrue(layout.findViewByPosition(20).requestFocus());
		layout.scrollToPositionWithOffset(20, 400);
		lay(450);
		rows.ids.set(20, 100L);
		changed();
		assertFocus(100, 350);
	}

	@Test
	public void aListSentElsewhereStaysThere() {
		focus(20);
		layout.scrollToPositionWithOffset(40, -30);
		lay(450);
		assertEquals(-30, layout.findViewByPosition(40).getTop());
		assertFocus(41, 70);
	}
}
