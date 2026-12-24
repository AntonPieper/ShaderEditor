package de.markusfisch.android.shadereditor.widget;

import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;

import java.util.List;

import de.markusfisch.android.shadereditor.R;

// The rendered comments of a CodeView for a screen reader: each heading,
// paragraph, item and row in view is a node in the code's, read as its words; a
// double tap opens the source there. The code's own node stays what
// CodeAccessibility makes of it.
final class DocReader extends ExploreByTouchHelper {
	// An id is the index of the comment and, in these bits, of the stop.
	private static final int STOP_BITS = 12;

	private final CodeView view;
	private final AccessibilityNodeProvider provider;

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
				return pages.performAction(id, action, arguments);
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

	// Null for one that is gone.
	@Nullable
	private DocPage.Stop stop(int id) {
		LineBlocks.Block doc = view.docs().rendered(id >> STOP_BITS);
		int stop = id & (1 << STOP_BITS) - 1;
		return doc != null && stop < RenderedDocs.page(doc).stops().size()
				? RenderedDocs.page(doc).stops().get(stop) : null;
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
		int top = view.getScrollY();
		RenderedDocs docs = view.docs();
		for (int i = docs.firstInView(), last = docs.lastInView(); i <= last;
				++i) {
			LineBlocks.Block doc = docs.rendered(i);
			int count = doc != null ? Math.min(1 << STOP_BITS,
					RenderedDocs.page(doc).stops().size()) : 0;
			for (int k = 0; k < count; ++k) {
				int id = i << STOP_BITS | k;
				Rect bounds = bounds(id, stop(id));
				if (bounds.bottom > top &&
						bounds.top < top + view.getHeight()) {
					ids.add(id);
				}
			}
		}
	}

	@Override
	protected void onPopulateNodeForVirtualView(int id,
			@NonNull AccessibilityNodeInfoCompat node) {
		DocPage.Stop stop = stop(id);
		node.setText(stop != null ? stop.said() : "");
		node.setBoundsInParent(stop != null ? bounds(id, stop) : new Rect());
		if (stop == null) {
			return;
		}
		node.setHeading(stop.isHeading());
		// While numbers are tuned the code takes no caret.
		if (!view.hearsTaps()) {
			node.addAction(new AccessibilityNodeInfoCompat
					.AccessibilityActionCompat(
					AccessibilityNodeInfoCompat.ACTION_CLICK,
					view.getContext().getString(R.string.a11y_doc_source)));
		}
	}

	@Override
	protected boolean onPerformActionForVirtualView(int id, int action,
			@Nullable Bundle arguments) {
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
