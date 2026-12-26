package de.markusfisch.android.shadereditor.widget;

import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.syntax.DocEdit;

// The rendered comments of a CodeView for a screen reader: each heading,
// paragraph, item and row in view is a node in the code's, read as its words; a
// double tap puts the caret there, or opens the source of one that is not
// written in as it stands. The code's own node stays what CodeAccessibility
// makes of it. The button of the row under a line is a node too, as it is
// only painted.
//
// A service goes from node to node, only to those in view, and scrolls by
// itself only lists and the like, no text field. So the one before and the one
// after the one with its focus are always there, at the view's edge while they
// are beyond it, and what gets the focus scrolls into view.
final class DocReader extends ExploreByTouchHelper {
	// An id is the index of the comment and, in these bits, of the stop.
	private static final int STOP_BITS = 12;
	// The row's button, past every comment's ids.
	private static final int BUTTON = 1 << 30;

	private final CodeView view;
	private final AccessibilityNodeProvider provider;
	// While a finger explores nothing moves under it.
	private boolean explored;

	DocReader(CodeView view) {
		super(view);
		this.view = view;
		AccessibilityNodeProvider pages = (AccessibilityNodeProvider)
				getAccessibilityNodeProvider(view).getProvider();
		provider = new AccessibilityNodeProvider() {
			@Override
			public AccessibilityNodeInfo createAccessibilityNodeInfo(int id) {
				return pages.createAccessibilityNodeInfo(id);
			}

			@Override
			public boolean performAction(int id, int action,
					Bundle arguments) {
				DocPage.Stop stop = action ==
						AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS &&
						id != HOST_VIEW_ID && !explored ? stop(id) : null;
				if (stop != null) {
					Rect bounds = bounds(id, stop);
					view.scrollIntoView(bounds.top, bounds.bottom);
				}
				boolean done = pages.performAction(id, action, arguments);
				if (id != HOST_VIEW_ID && (action == AccessibilityNodeInfo
						.ACTION_ACCESSIBILITY_FOCUS || action ==
						AccessibilityNodeInfo
								.ACTION_CLEAR_ACCESSIBILITY_FOCUS)) {
					// Others are beside it now.
					invalidateRoot();
				}
				return done;
			}

			@Override
			public AccessibilityNodeInfo findFocus(int focus) {
				return pages.findFocus(focus);
			}

			// The framework asks a view with a provider only here.
			@RequiresApi(Build.VERSION_CODES.O)
			@Override
			public void addExtraDataToAccessibilityNodeInfo(int id,
					AccessibilityNodeInfo info, String key,
					Bundle arguments) {
				if (id == HOST_VIEW_ID) {
					view.addExtraDataToAccessibilityNodeInfo(info, key,
							arguments);
				}
			}
		};
	}

	AccessibilityNodeProvider provider() {
		return provider;
	}

	boolean hovers(MotionEvent event) {
		explored = event.getActionMasked() != MotionEvent.ACTION_HOVER_EXIT;
		return dispatchHoverEvent(event);
	}

	private int stops(int doc) {
		LineBlocks.Block block = view.docs().rendered(doc);
		return block == null ? 0 : Math.min(1 << STOP_BITS,
				RenderedDocs.page(block).stops().size());
	}

	// The stop a step of 1 or -1 from id, in its page or another.
	private int beside(int id, int step) {
		int doc = id >> STOP_BITS;
		int stop = (id & (1 << STOP_BITS) - 1) + step;
		if (stop >= 0 && stop < stops(doc)) {
			return id + step;
		}
		for (doc += step; doc >= 0 && doc < view.docs().size(); doc += step) {
			int count = stops(doc);
			if (count > 0) {
				return doc << STOP_BITS | (step > 0 ? 0 : count - 1);
			}
		}
		return INVALID_ID;
	}

	// Beside the one with the focus, which is in view.
	private boolean isBesideFocus(int id) {
		int focused = getAccessibilityFocusedVirtualViewId();
		DocPage.Stop stop = focused != INVALID_ID ? stop(focused) : null;
		return stop != null && isInView(bounds(focused, stop)) &&
				(id == beside(focused, 1) || id == beside(focused, -1));
	}

	private boolean isInView(Rect bounds) {
		return bounds.bottom > view.shownTop() &&
				bounds.top < view.shownBottom();
	}

	// Null for one that is gone.
	@Nullable
	private DocPage.Stop stop(int id) {
		if (id == BUTTON) {
			return null;
		}
		LineBlocks.Block doc = view.docs().rendered(id >> STOP_BITS);
		int stop = id & (1 << STOP_BITS) - 1;
		return doc != null && stop < RenderedDocs.page(doc).stops().size()
				? RenderedDocs.page(doc).stops().get(stop) : null;
	}

	// With the name first that is of no parameter.
	private String said(int id, DocPage.Stop stop) {
		LineBlocks.Block doc = view.docs().rendered(id >> STOP_BITS);
		for (DocEdit.Param name : view.docs().wrong(doc)) {
			if (RenderedDocs.page(doc).isIn(stop, name.start())) {
				return view.getContext().getString(R.string.a11y_no_parameter,
						name.name()) + ". " + stop.said();
			}
		}
		return stop.said();
	}

	// In the view's content, as it is scrolled.
	private Rect bounds(int id, DocPage.Stop stop) {
		LineBlocks.Block doc = view.docs().rendered(id >> STOP_BITS);
		Rect bounds = RenderedDocs.page(doc).bounds(stop);
		bounds.offset(view.getScrollX() + Math.round(view.textLeft(
						view.getDocument().text().lineCount())),
				Math.round(view.lineTop(doc.from())));
		return bounds;
	}

	@Override
	protected int getVirtualViewAt(float x, float y) {
		Rect button = view.saidButton();
		if (button != null && button.contains((int) x + view.getScrollX(),
				(int) y + view.getScrollY())) {
			return BUTTON;
		}
		LineBlocks.Block doc = view.getDocument() == null ? null
				: view.docs().hiding(view.lineAt(y + view.getScrollY()));
		DocPage page = doc != null ? RenderedDocs.page(doc) : null;
		if (page == null) {
			return INVALID_ID;
		}
		float into = y + view.getScrollY() - view.lineTop(doc.from());
		List<DocPage.Stop> stops = page.stops();
		for (int i = 0; i < stops.size(); ++i) {
			// The air behind one is its.
			if (into < page.bounds(stops.get(i)).bottom ||
					i == stops.size() - 1) {
				return view.docs().indexOf(doc) << STOP_BITS | i;
			}
		}
		return INVALID_ID;
	}

	@Override
	protected void getVisibleVirtualViews(List<Integer> ids) {
		RenderedDocs docs = view.docs();
		for (int i = docs.firstInView(), last = docs.lastInView(); i <= last;
				++i) {
			for (int k = 0, count = stops(i); k < count; ++k) {
				int id = i << STOP_BITS | k;
				if (isInView(bounds(id, stop(id)))) {
					ids.add(id);
				}
			}
		}
		int focused = ids.indexOf(getAccessibilityFocusedVirtualViewId());
		if (focused >= 0) {
			int before = beside(ids.get(focused), -1);
			int after = beside(ids.get(focused), 1);
			if (focused == ids.size() - 1 && after != INVALID_ID) {
				ids.add(after);
			}
			if (focused == 0 && before != INVALID_ID) {
				ids.add(0, before);
			}
		}
		Rect button = view.saidButton();
		if (button != null && isInView(button)) {
			// Between the pages above and below it.
			int at = ids.size();
			while (at > 0 && bounds(ids.get(at - 1),
					stop(ids.get(at - 1))).top > button.top) {
				--at;
			}
			ids.add(at, BUTTON);
		}
	}

	@Override
	protected void onPopulateNodeForVirtualView(int id,
			@NonNull AccessibilityNodeInfoCompat node) {
		if (id == BUTTON) {
			Rect button = view.saidButton();
			String label = view.saidButtonLabel();
			node.setText(label != null ? label : "");
			node.setBoundsInParent(button != null ? button : new Rect());
			node.setClassName(Button.class.getName());
			node.addAction(AccessibilityNodeInfoCompat
					.AccessibilityActionCompat.ACTION_CLICK);
			return;
		}
		DocPage.Stop stop = stop(id);
		node.setText(stop != null ? said(id, stop) : "");
		Rect bounds = stop != null ? bounds(id, stop) : new Rect();
		if (stop != null && !isInView(bounds) && isBesideFocus(id)) {
			int line = view.getLineHeight();
			boolean above = bounds.top < view.shownTop();
			bounds.offsetTo(bounds.left, above ? view.shownTop()
					: view.shownBottom() - line);
			bounds.bottom = bounds.top + line;
		}
		node.setBoundsInParent(bounds);
		if (stop == null) {
			return;
		}
		node.setHeading(stop.isHeading());
		// While numbers are tuned the code takes no caret.
		if (!view.hearsTaps()) {
			node.addAction(new AccessibilityNodeInfoCompat
					.AccessibilityActionCompat(
					AccessibilityNodeInfoCompat.ACTION_CLICK,
					view.getContext().getString(view.docs().writes()
							? R.string.a11y_doc_write
							: R.string.a11y_doc_source)));
		}
	}

	@Override
	protected boolean onPerformActionForVirtualView(int id, int action,
			@Nullable Bundle arguments) {
		if (id == BUTTON && action == AccessibilityNodeInfoCompat.ACTION_CLICK) {
			view.pressSaidButton();
			return true;
		}
		DocPage.Stop stop = stop(id);
		if (action != AccessibilityNodeInfoCompat.ACTION_CLICK ||
				stop == null || view.hearsTaps()) {
			return false;
		}
		LineBlocks.Block doc = view.docs().rendered(id >> STOP_BITS);
		view.openSource(view.getDocument().text().lineStart(doc.from()) +
						RenderedDocs.page(doc).sourceOf(stop),
				bounds(id, stop).top - view.getScrollY() +
						view.getLineHeight() / 2f);
		return true;
	}
}
