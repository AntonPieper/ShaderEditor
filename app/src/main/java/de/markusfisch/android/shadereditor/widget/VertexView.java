package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Region;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;

import com.google.android.material.button.MaterialButton;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.VertexFacts;
import de.markusfisch.android.shadereditor.project.HostDirective;

/**
 * Lies over the preview while a vertex shader is shown: it says where in
 * the screen the picture lies, draws its edge and the vertex chosen, and
 * takes the touches, so that the shader gets none. A finger drags, two
 * zoom, a tap picks the nearest vertex, and Fit shows the whole picture.
 */
@SuppressLint("ViewConstructor")
public final class VertexView extends FrameLayout {
	/** What the engine is told. */
	public interface Target {
		/** Draw the net with the picture at scale, moved by x and y. */
		void setLookView(float scale, float x, float y);

		/** Pick the vertex near x, y, within the radius. */
		void pickVertex(float x, float y, float radiusX, float radiusY);
	}

	// How far from a vertex a tap still picks it.
	private static final int TAP_DP = 24;
	// Below this many times the whole view, zooming out ends.
	private static final float MIN_ZOOM = .25f;
	private static final float MAX_ZOOM = 64f;

	private final Target target;
	private final float dp;
	private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint outside = new Paint();
	private final Paint lines = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final MaterialButton fit;
	private final GestureDetector gestures;
	private final ScaleGestureDetector pinch;
	// Where of the view nothing lies over the picture.
	private final Rect free = new Rect();
	// Whether the view was moved by hand or to a vertex; else it shows the
	// whole picture in what is free.
	private boolean moved;
	private float scale = 1f;
	private float moveX;
	private float moveY;
	@Nullable
	private VertexFacts.Vertex chosen;
	@Nullable
	private HostDirective.Draw draw;
	// The vertex the view was moved to last.
	private int shown = -1;
	// The vertex whose copy the view keeps in what is free, until a finger
	// moves it.
	@Nullable
	private VertexFacts.Vertex followed;

	public VertexView(@NonNull Context context, @NonNull Target target) {
		super(context);
		this.target = target;
		dp = getResources().getDisplayMetrics().density;
		setWillNotDraw(false);
		ViewCompat.setScreenReaderFocusable(this, true);
		edge.setStyle(Paint.Style.STROKE);
		edge.setStrokeWidth(dp);
		edge.setColor(Color.argb(160, 255, 255, 255));
		outside.setColor(Color.argb(14, 255, 255, 255));
		lines.setStyle(Paint.Style.STROKE);
		lines.setStrokeWidth(1.5f * dp);
		lines.setColor(Color.argb(240, 255, 255, 255));
		fit = new MaterialButton(context, null,
				com.google.android.material.R.attr.materialButtonTonalStyle);
		fit.setText(R.string.passes_fit);
		fit.setMinHeight(Math.round(48 * dp));
		fit.setForeground(ContextCompat.getDrawable(context,
				R.drawable.focus_ring));
		fit.setOnClickListener(v -> fit());
		fit.setVisibility(GONE);
		addView(fit, new LayoutParams(LayoutParams.WRAP_CONTENT,
				LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT));
		gestures = new GestureDetector(context,
				new GestureDetector.SimpleOnGestureListener() {
					@Override
					public boolean onDown(@NonNull MotionEvent e) {
						return true;
					}

					@Override
					public boolean onScroll(@Nullable MotionEvent from,
							@NonNull MotionEvent to, float x, float y) {
						if (!pinch.isInProgress()) {
							move(-x, -y);
						}
						return true;
					}

					@Override
					public boolean onSingleTapUp(@NonNull MotionEvent e) {
						pick(e.getX(), e.getY());
						return true;
					}
				});
		// A finger that rests before it drags drags all the same.
		gestures.setIsLongpressEnabled(false);
		pinch = new ScaleGestureDetector(context,
				new ScaleGestureDetector.SimpleOnScaleGestureListener() {
					@Override
					public boolean onScale(@NonNull ScaleGestureDetector d) {
						zoom(d.getScaleFactor(), d.getFocusX(), d.getFocusY());
						return true;
					}
				});
	}

	@SuppressLint("ClickableViewAccessibility")
	@Override
	public boolean onTouchEvent(@NonNull MotionEvent event) {
		pinch.onTouchEvent(event);
		gestures.onTouchEvent(event);
		return true;
	}

	/** Take where of this view nothing lies over the picture. */
	void setFree(@NonNull Rect free) {
		if (!this.free.equals(free)) {
			this.free.set(free);
			apply();
			if (followed != null) {
				bring(followed);
			}
		}
	}

	/** Forget the vertex and go back to the whole picture. */
	void reset(@Nullable HostDirective.Draw draw) {
		this.draw = draw;
		chosen = null;
		followed = null;
		shown = -1;
		moved = false;
		apply();
	}

	/** Bring the next one marked into view, also the same again. */
	void bringAgain() {
		shown = -1;
	}

	/** Mark chosen, and bring it into view when it is new. */
	void setChosen(@Nullable VertexFacts.Vertex chosen) {
		this.chosen = chosen;
		if (chosen == null) {
			shown = -1;
			followed = null;
		} else if (chosen.number() != shown) {
			shown = chosen.number();
			bring(chosen);
		}
		invalidate();
	}

	private void fit() {
		followed = null;
		moved = false;
		apply();
	}

	// The scale at which the whole picture fits what is free.
	private float whole() {
		if (getWidth() == 0 || getHeight() == 0 || free.isEmpty()) {
			return .9f;
		}
		return .9f * Math.min(free.width() / (float) getWidth(),
				free.height() / (float) getHeight());
	}

	// The view of the screen to the engine, and drawn again.
	private void apply() {
		if (getWidth() == 0 || getHeight() == 0) {
			return;
		}
		if (!moved) {
			scale = whole();
			var at = free.isEmpty() ? new Rect(0, 0, getWidth(), getHeight())
					: free;
			moveX = at.exactCenterX() * 2f / getWidth() - 1f;
			moveY = 1f - at.exactCenterY() * 2f / getHeight();
		}
		target.setLookView(scale, moveX, moveY);
		fit.setVisibility(moved ? VISIBLE : GONE);
		placeFit();
		invalidate();
	}

	private float pixelX(float x) {
		return (x * scale + moveX + 1f) / 2f * getWidth();
	}

	private float pixelY(float y) {
		return (1f - (y * scale + moveY)) / 2f * getHeight();
	}

	private void move(float x, float y) {
		followed = null;
		moved = true;
		moveX += x * 2f / getWidth();
		moveY -= y * 2f / getHeight();
		apply();
	}

	// Zoomed about x, y, which keeps what is under it in place.
	private void zoom(float by, float x, float y) {
		followed = null;
		float whole = whole();
		float next = Math.max(whole * MIN_ZOOM,
				Math.min(whole * MAX_ZOOM, scale * by));
		float k = next / scale;
		float ndcX = x * 2f / getWidth() - 1f;
		float ndcY = 1f - y * 2f / getHeight();
		moveX = ndcX + (moveX - ndcX) * k;
		moveY = ndcY + (moveY - ndcY) * k;
		scale = next;
		moved = true;
		apply();
	}

	private void pick(float x, float y) {
		float ndcX = x * 2f / getWidth() - 1f;
		float ndcY = 1f - y * 2f / getHeight();
		target.pickVertex((ndcX - moveX) / scale, (ndcY - moveY) / scale,
				TAP_DP * dp * 2f / getWidth() / scale,
				TAP_DP * dp * 2f / getHeight() / scale);
	}

	// Near enough that the copy of chosen fills a good part of what is
	// free. A copy that is only a point, or that does not fit however far
	// away, as with a vertex almost at the camera, leaves the scale: then
	// chosen itself is centred where it is out of sight.
	private void bring(@NonNull VertexFacts.Vertex chosen) {
		followed = chosen;
		if (getWidth() == 0 || free.isEmpty()) {
			return;
		}
		float left = Float.MAX_VALUE;
		float right = -Float.MAX_VALUE;
		float bottom = Float.MAX_VALUE;
		float top = -Float.MAX_VALUE;
		var copy = chosen.copy();
		for (int i = 0; i + 1 < copy.length; i += 2) {
			if (!Float.isNaN(copy[i])) {
				left = Math.min(left, copy[i]);
				right = Math.max(right, copy[i]);
				bottom = Math.min(bottom, copy[i + 1]);
				top = Math.max(top, copy[i + 1]);
			}
		}
		float wide = (right - left) / 2f * getWidth();
		float high = (top - bottom) / 2f * getHeight();
		float whole = whole();
		float fits = .9f * Math.min(free.width() / Math.max(wide, 1f),
				free.height() / Math.max(high, 1f));
		float next = scale;
		if (Math.max(wide, high) > 0 && fits >= whole * MIN_ZOOM) {
			next = Math.max(Math.min(whole, fits),
					Math.min(whole * MAX_ZOOM, fits * .7f));
		}
		float[] at = position(chosen);
		if (next != scale) {
			scale = next;
			centre((left + right) / 2f, (top + bottom) / 2f);
		} else if (at != null && !free.contains(Math.round(pixelX(at[0])),
				Math.round(pixelY(at[1])))) {
			centre(at[0], at[1]);
		} else {
			return;
		}
		moved = true;
		apply();
	}

	private void centre(float x, float y) {
		moveX = free.exactCenterX() * 2f / getWidth() - 1f - x * scale;
		moveY = 1f - free.exactCenterY() * 2f / getHeight() - y * scale;
	}

	// Where chosen lies, over w; null where GL draws it nowhere.
	@Nullable
	private static float[] position(@NonNull VertexFacts.Vertex chosen) {
		if (chosen.values().isEmpty()) {
			return null;
		}
		var p = chosen.values().get(0).values();
		if (p.length < 4 || !(p[3] > 0)) {
			return null;
		}
		float x = (float) (p[0] / p[3]);
		float y = (float) (p[1] / p[3]);
		return Float.isNaN(x) || Float.isNaN(y) || Float.isInfinite(x) ||
				Float.isInfinite(y) ? null : new float[]{x, y};
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldW, int oldH) {
		super.onSizeChanged(w, h, oldW, oldH);
		post(this::apply);
	}

	private void placeFit() {
		if (fit.getVisibility() != VISIBLE || free.isEmpty()) {
			return;
		}
		var params = (LayoutParams) fit.getLayoutParams();
		fit.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
		int left = free.right - fit.getMeasuredWidth() - Math.round(8 * dp);
		int top = free.bottom - fit.getMeasuredHeight() - Math.round(8 * dp);
		if (params.leftMargin != left || params.topMargin != top) {
			params.leftMargin = left;
			params.topMargin = top;
			fit.setLayoutParams(params);
		}
	}

	@Override
	protected void onDraw(@NonNull Canvas canvas) {
		float left = pixelX(-1);
		float right = pixelX(1);
		float top = pixelY(1);
		float bottom = pixelY(-1);
		canvas.save();
		canvas.clipRect(left, top, right, bottom, Region.Op.DIFFERENCE);
		canvas.drawRect(0, 0, getWidth(), getHeight(), outside);
		canvas.restore();
		canvas.drawRect(left, top, right, bottom, edge);
		if (chosen == null) {
			return;
		}
		drawCopy(canvas, chosen);
		var at = position(chosen);
		if (at != null) {
			float x = pixelX(at[0]);
			float y = pixelY(at[1]);
			dot.setColor(Color.BLACK);
			canvas.drawCircle(x, y, 7 * dp, dot);
			dot.setColor(0xffffa657);
			canvas.drawCircle(x, y, 5 * dp, dot);
		}
	}

	// The edges and vertices of the copy the chosen vertex is in.
	private void drawCopy(@NonNull Canvas canvas,
			@NonNull VertexFacts.Vertex chosen) {
		var copy = chosen.copy();
		int n = copy.length / 2;
		if (draw == null || n == 0) {
			return;
		}
		switch (draw.mode()) {
			case TRIANGLES -> {
				for (int i = 0; i + 2 < n; i += 3) {
					line(canvas, copy, i, i + 1);
					line(canvas, copy, i + 1, i + 2);
					line(canvas, copy, i + 2, i);
				}
			}
			case TRIANGLE_STRIP -> {
				line(canvas, copy, 0, 1);
				for (int i = 2; i < n; ++i) {
					line(canvas, copy, i - 2, i);
					line(canvas, copy, i - 1, i);
				}
			}
			case TRIANGLE_FAN -> {
				line(canvas, copy, 0, 1);
				for (int i = 2; i < n; ++i) {
					line(canvas, copy, 0, i);
					line(canvas, copy, i - 1, i);
				}
			}
			case LINES -> {
				for (int i = 0; i + 1 < n; i += 2) {
					line(canvas, copy, i, i + 1);
				}
			}
			case LINE_STRIP, LINE_LOOP -> {
				for (int i = 1; i < n; ++i) {
					line(canvas, copy, i - 1, i);
				}
				if (draw.mode() == HostDirective.Mode.LINE_LOOP) {
					line(canvas, copy, n - 1, 0);
				}
			}
			default -> {
			}
		}
		dot.setColor(Color.WHITE);
		for (int i = 0; i < n; ++i) {
			if (!Float.isNaN(copy[2 * i])) {
				canvas.drawCircle(pixelX(copy[2 * i]),
						pixelY(copy[2 * i + 1]), 2 * dp, dot);
			}
		}
	}

	private void line(@NonNull Canvas canvas, @NonNull float[] copy,
			int a, int b) {
		if (b < copy.length / 2 && !Float.isNaN(copy[2 * a]) &&
				!Float.isNaN(copy[2 * b])) {
			canvas.drawLine(pixelX(copy[2 * a]), pixelY(copy[2 * a + 1]),
					pixelX(copy[2 * b]), pixelY(copy[2 * b + 1]), lines);
		}
	}
}
