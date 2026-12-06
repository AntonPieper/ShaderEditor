package de.markusfisch.android.shadereditor.widget;

import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.MetricAffectingSpan;
import android.text.style.StyleSpan;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.AttrRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.view.ViewCompat;
import androidx.core.widget.TextViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.shape.ShapeAppearanceModel;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender.Block;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender.Kind;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender.Target;
import de.markusfisch.android.shadereditor.navigation.ImageDecode;

/**
 * A Markdown page, one row per block, so that only what shows is laid
 * out. A picture of the folder is read off the main thread at no more
 * than the screen; a picture on the web is never loaded: its row names
 * it and its address, and a tap opens the address in the browser.
 */
public final class MarkdownView extends RecyclerView {
	/** The files of the Markdown file's folder, by paths relative to it. */
	public interface Files {
		/** At most limit bytes of the file; called off the main thread. */
		byte[] read(@NonNull String path, int limit) throws IOException;

		/** Opens the file (or folder, ending in "/"), as its row does. */
		void open(@NonNull String path);
	}

	private static final int TEXT = 0;
	private static final int PICTURE = 1;
	private static final int RULE = 2;
	private static final int PICTURE_LIMIT = 32 << 20;
	private static final Executor READING = Executors.newSingleThreadExecutor();

	private final Handler main = new Handler(Looper.getMainLooper());
	private final LruCache<String, Bitmap> pictures = new LruCache<>(
			(int) (Runtime.getRuntime().maxMemory() / 8)) {
		@Override
		protected int sizeOf(String key, Bitmap bitmap) {
			return bitmap.getByteCount();
		}
	};
	private final Set<String> unreadable = new HashSet<>();
	private final Set<String> reading = new HashSet<>();
	private final float dp = getResources().getDisplayMetrics().density;
	private final Rows rows = new Rows();
	private List<Block> blocks = new ArrayList<>();
	private Files files;
	private Runnable openAsText;
	private boolean cut;

	public MarkdownView(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		setLayoutManager(new LinearLayoutManager(context));
		setAdapter(rows);
	}

	/** Shows page; openAsText is offered where the page is cut. */
	@SuppressLint("NotifyDataSetChanged")
	public void setPage(@NonNull MarkdownRender.Page page,
			@NonNull Files files, @NonNull Runnable openAsText) {
		this.files = files;
		this.openAsText = openAsText;
		blocks = new ArrayList<>(page.blocks());
		if (blocks.isEmpty()) {
			blocks.add(MarkdownRender.blocks(
					getContext().getString(R.string.markdown_empty)).get(0));
		}
		cut = page.cut();
		if (cut) {
			blocks.addAll(MarkdownRender.blocks("***"));
		}
		// A new page: every row is another.
		rows.notifyDataSetChanged();
	}

	// The one place a tap on a picture goes: a later "tap to load" for
	// pictures on the web replaces the browser here.
	private void tapPicture(@NonNull Block block) {
		go(block.link() != null ? block.link() : block.source());
	}

	private void go(@NonNull Target target) {
		if (!target.web()) {
			files.open(target.path());
			return;
		}
		try {
			getContext().startActivity(new Intent(Intent.ACTION_VIEW,
					Uri.parse(target.path())));
		} catch (ActivityNotFoundException e) {
			Toast.makeText(getContext(), R.string.cannot_open_content,
					Toast.LENGTH_SHORT).show();
		}
	}

	private int color(@AttrRes int attr) {
		return MaterialColors.getColor(this, attr);
	}

	private void style(@NonNull TextView view, @AttrRes int attr) {
		TextViewCompat.setTextAppearance(view, resolve(attr));
	}

	private int resolve(@AttrRes int attr) {
		TypedValue value = new TypedValue();
		getContext().getTheme().resolveAttribute(attr, value, true);
		return value.resourceId;
	}

	@NonNull
	private CharSequence spans(@NonNull MarkdownRender.Text text) {
		SpannableString spans = new SpannableString(text.text());
		Typeface font = ShaderEditorApp.preferences.getFont();
		for (MarkdownRender.Mark mark : text.marks()) {
			Object[] styles = switch (mark.style()) {
				case EMPHASIS -> new Object[]{new StyleSpan(Typeface.ITALIC)};
				case STRONG -> new Object[]{new StyleSpan(Typeface.BOLD)};
				case CODE -> new Object[]{new Mono(font, .9f),
						new BackgroundColorSpan(color(com.google.android
								.material.R.attr.colorSurfaceContainerHighest))};
				case SITE -> new Object[]{new ForegroundColorSpan(color(
						com.google.android.material.R.attr.colorOnSurfaceVariant))};
				case LINK -> new Object[]{new ClickableSpan() {
					@Override
					public void onClick(@NonNull View widget) {
						go(mark.target());
					}
				}};
			};
			for (Object style : styles) {
				spans.setSpan(style, mark.start(), mark.end(),
						Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			}
		}
		return spans;
	}

	// The block as text: its role, its spans, and how it stands.
	private void bindText(@NonNull TextView view, @NonNull Block block) {
		Kind kind = block.kind();
		boolean code = kind == Kind.CODE;
		int level = block.level();
		style(view, kind != Kind.HEADING
				? code ? com.google.android.material.R.attr.textAppearanceBodyMedium
				: com.google.android.material.R.attr.textAppearanceBodyLarge
				: level == 1
				? com.google.android.material.R.attr.textAppearanceHeadlineMedium
				: level == 2
				? com.google.android.material.R.attr.textAppearanceTitleLarge
				: com.google.android.material.R.attr.textAppearanceTitleMedium);
		view.setTextColor(color(kind == Kind.QUOTE
				? com.google.android.material.R.attr.colorOnSurfaceVariant
				: com.google.android.material.R.attr.colorOnSurface));
		view.setBackgroundResource(code ? R.drawable.docs_code_box : 0);
		int pad = code ? Math.round(12 * dp) : 0;
		view.setPadding(pad, pad, pad, pad);
		view.setTypeface(code ? ShaderEditorApp.preferences.getFont() : null);
		ViewCompat.setAccessibilityHeading(view, kind == Kind.HEADING);
		CharSequence text = code ? code(view, block.text().text())
				: spans(block.text());
		if (kind == Kind.ITEM || kind == Kind.QUOTE) {
			SpannableString margin = new SpannableString(text);
			margin.setSpan(new Margin(block, view.getPaint()), 0,
					margin.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE);
			text = margin;
		}
		view.setText(text);
	}

	// Code with tabs at the editor's width, each line wrapped two
	// characters further in than it starts.
	@NonNull
	private CharSequence code(@NonNull TextView view, @NonNull String code) {
		StringBuilder tab = new StringBuilder();
		for (int i = ShaderEditorApp.preferences.getTabWidth(); i > 0; --i) {
			tab.append(' ');
		}
		SpannableString spans = new SpannableString(code.replace("\t", tab));
		float space = view.getPaint().measureText(" ");
		String text = spans.toString();
		for (int start = 0; start <= text.length(); ) {
			int end = text.indexOf('\n', start);
			end = end < 0 ? text.length() : end;
			int lead = start;
			while (lead < end && text.charAt(lead) == ' ') {
				++lead;
			}
			spans.setSpan(new LeadingMarginSpan.Standard(0,
							Math.round((lead - start + 2) * space)), start, end,
					Spanned.SPAN_INCLUSIVE_INCLUSIVE);
			start = end + 1;
		}
		return spans;
	}

	private void bindPicture(@NonNull ViewGroup row, @NonNull Block block) {
		ImageView image = (ImageView) row.getChildAt(0);
		TextView named = (TextView) row.getChildAt(1);
		String path = block.source().path();
		Bitmap bitmap = block.source().web() ? null : pictures.get(path);
		boolean byName = bitmap == null && (block.source().web() ||
				unreadable.contains(path));
		image.setVisibility(bitmap != null ? VISIBLE : GONE);
		named.setVisibility(byName ? VISIBLE : GONE);
		row.setOnClickListener(v -> tapPicture(block));
		row.setClickable(byName || block.link() != null);
		String alt = block.text().text();
		if (bitmap != null) {
			DisplayMetrics metrics = getResources().getDisplayMetrics();
			int width = Math.min(getWidth() - getPaddingLeft() -
					getPaddingRight(), Math.round(bitmap.getWidth() * dp));
			int height = Math.min(metrics.heightPixels / 2,
					width * bitmap.getHeight() / bitmap.getWidth());
			image.setLayoutParams(new FrameLayout.LayoutParams(
					height * bitmap.getWidth() / bitmap.getHeight(), height));
			image.setImageBitmap(bitmap);
			image.setContentDescription(alt.isEmpty() ? path : alt);
		} else if (byName) {
			SpannableString text = new SpannableString((alt.isEmpty()
					? getContext().getString(R.string.markdown_picture)
					: alt) + "\n" + path);
			text.setSpan(new ForegroundColorSpan(color(
							androidx.appcompat.R.attr.colorPrimary)),
					text.length() - path.length(), text.length(),
					Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			named.setText(text);
		} else {
			read(path);
		}
	}

	private void read(@NonNull String path) {
		if (!reading.add(path)) {
			return;
		}
		DisplayMetrics metrics = getResources().getDisplayMetrics();
		Files from = files;
		READING.execute(() -> {
			Bitmap bitmap = null;
			try {
				byte[] bytes = from.read(path, PICTURE_LIMIT);
				BitmapFactory.Options options = new BitmapFactory.Options();
				options.inJustDecodeBounds = true;
				BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
				options.inSampleSize = ImageDecode.whole(options.outWidth,
						options.outHeight, metrics.widthPixels,
						(long) metrics.widthPixels * metrics.heightPixels)
						.sample();
				options.inJustDecodeBounds = false;
				bitmap = BitmapFactory.decodeByteArray(bytes, 0,
						bytes.length, options);
			} catch (IOException | RuntimeException e) {
				// Shown by its name and path.
			}
			Bitmap read = bitmap;
			main.post(() -> {
				reading.remove(path);
				if (read != null) {
					pictures.put(path, read);
				} else {
					unreadable.add(path);
				}
				rows.notifyItemRangeChanged(0, rows.getItemCount());
			});
		});
	}

	@NonNull
	private View row(int type) {
		Context context = getContext();
		if (type == RULE) {
			View rule = new View(context);
			rule.setBackgroundColor(color(
					com.google.android.material.R.attr.colorOutlineVariant));
			return rule;
		} else if (type == TEXT) {
			TextView text = new TextView(context);
			text.setMovementMethod(LinkMovementMethod.getInstance());
			text.setLinkTextColor(color(androidx.appcompat.R.attr.colorPrimary));
			ViewCompat.enableAccessibleClickableSpanSupport(text);
			return text;
		}
		ViewGroup row = new FrameLayout(context);
		ImageView image = new ImageView(context);
		image.setScaleType(ImageView.ScaleType.FIT_XY);
		image.setClipToOutline(true);
		image.setOutlineProvider(new android.view.ViewOutlineProvider() {
			@Override
			public void getOutline(View view, android.graphics.Outline outline) {
				outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
						8 * dp);
			}
		});
		row.addView(image);
		TextView named = new TextView(context);
		style(named, com.google.android.material.R.attr.textAppearanceBodyLarge);
		named.setMinHeight(Math.round(56 * dp));
		named.setGravity(android.view.Gravity.CENTER_VERTICAL);
		int pad = Math.round(16 * dp);
		named.setPadding(pad, Math.round(8 * dp), pad, Math.round(8 * dp));
		named.setCompoundDrawablePadding(pad);
		named.setCompoundDrawablesRelativeWithIntrinsicBounds(
				R.drawable.ic_image, 0, 0, 0);
		TextViewCompat.setCompoundDrawableTintList(named,
				android.content.res.ColorStateList.valueOf(color(
						com.google.android.material.R.attr.colorOnSurfaceVariant)));
		MaterialShapeDrawable box = new MaterialShapeDrawable(
				ShapeAppearanceModel.builder().setAllCornerSizes(12 * dp)
						.build());
		box.setFillColor(android.content.res.ColorStateList.valueOf(0));
		box.setStroke(dp, color(
				com.google.android.material.R.attr.colorOutlineVariant));
		named.setBackground(box);
		row.addView(named, new ViewGroup.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT));
		row.setForeground(AppCompatResources.getDrawable(context, resolve(
				android.R.attr.selectableItemBackground)));
		return row;
	}

	private final class Rows extends Adapter<ViewHolder> {
		@Override
		public int getItemCount() {
			return blocks.size() + (cut ? 1 : 0);
		}

		@Override
		public int getItemViewType(int position) {
			Kind kind = position < blocks.size()
					? blocks.get(position).kind()
					: Kind.PARAGRAPH;
			return kind == Kind.PICTURE ? PICTURE
					: kind == Kind.RULE ? RULE
					: TEXT;
		}

		@NonNull
		@Override
		public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent,
				int type) {
			View view = row(type);
			view.setLayoutParams(new LayoutParams(
					ViewGroup.LayoutParams.MATCH_PARENT,
					type == RULE ? Math.max(1, Math.round(dp))
							: ViewGroup.LayoutParams.WRAP_CONTENT));
			return new ViewHolder(view) {
			};
		}

		@Override
		public void onBindViewHolder(@NonNull ViewHolder holder,
				int position) {
			View view = holder.itemView;
			Block block = position < blocks.size()
					? blocks.get(position)
					: null;
			Block next = position + 1 < blocks.size()
					? blocks.get(position + 1)
					: null;
			LayoutParams params = (LayoutParams) view.getLayoutParams();
			params.topMargin = block == null || position == 0 ? 0
					: block.kind() == Kind.HEADING
					? Math.round((block.level() < 3 ? 12 : 8) * dp)
					: block.kind() == Kind.RULE ? Math.round(12 * dp) : 0;
			params.bottomMargin = Math.round(dp * (block == null ? 16
					: block.kind() == Kind.HEADING ? 8
					: block.kind() == Kind.RULE ? 24
					: block.kind() == Kind.ITEM && next != null &&
					next.kind() == Kind.ITEM ? 4 : 12));
			view.setLayoutParams(params);
			if (block == null) {
				// Where the page was cut: what it says, and Open as text.
				TextView text = (TextView) view;
				String open = getContext().getString(R.string.open_as_text);
				SpannableString said = new SpannableString(getContext()
						.getString(R.string.markdown_cut) + "  " + open);
				said.setSpan(new ClickableSpan() {
					@Override
					public void onClick(@NonNull View widget) {
						openAsText.run();
					}
				}, said.length() - open.length(), said.length(),
						Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
				style(text,
						com.google.android.material.R.attr.textAppearanceBodyMedium);
				text.setTextColor(color(
						com.google.android.material.R.attr.colorOnSurfaceVariant));
				text.setBackgroundResource(0);
				text.setPadding(0, 0, 0, 0);
				text.setTypeface(null);
				ViewCompat.setAccessibilityHeading(text, false);
				text.setText(said);
			} else if (block.kind() == Kind.PICTURE) {
				bindPicture((ViewGroup) view, block);
			} else if (block.kind() != Kind.RULE) {
				bindText((TextView) view, block);
			}
		}
	}

	// The editor's font for code in a line of text, a little smaller, as
	// a monospace face looks larger than the text around it.
	private static final class Mono extends MetricAffectingSpan {
		private final Typeface font;
		private final float scale;

		Mono(@NonNull Typeface font, float scale) {
			this.font = font;
			this.scale = scale;
		}

		@Override
		public void updateMeasureState(@NonNull TextPaint paint) {
			paint.setTypeface(font);
			paint.setTextSize(paint.getTextSize() * scale);
		}

		@Override
		public void updateDrawState(@NonNull TextPaint paint) {
			updateMeasureState(paint);
		}
	}

	// The margin of an item, with its bullet or number on its first
	// line, or of a quote, with its stripe.
	private final class Margin implements LeadingMarginSpan {
		private final Block block;
		private final float indent = 24 * dp;
		private final Paint paint;

		Margin(@NonNull Block block, @NonNull TextPaint text) {
			this.block = block;
			paint = new Paint(text);
			paint.setColor(color(block.kind() == Kind.QUOTE
					? com.google.android.material.R.attr.colorOutline
					: com.google.android.material.R.attr.colorOnSurface));
		}

		@Override
		public int getLeadingMargin(boolean first) {
			return Math.round(block.kind() == Kind.QUOTE
					? 16 * dp
					: indent * (block.level() + 1));
		}

		@Override
		public void drawLeadingMargin(@NonNull Canvas c, @NonNull Paint p,
				int x, int dir, int top, int baseline, int bottom,
				@NonNull CharSequence text, int start, int end,
				boolean first, @NonNull Layout layout) {
			if (block.kind() == Kind.QUOTE) {
				c.drawRect(x, top, x + dir * 3 * dp, bottom, paint);
				return;
			} else if (!first || start != 0) {
				return;
			}
			float right = x + dir * (indent * (block.level() + 1) - 8 * dp);
			if (!block.marker().isEmpty()) {
				paint.setTextAlign(dir > 0 ? Paint.Align.RIGHT
						: Paint.Align.LEFT);
				c.drawText(block.marker(), right, baseline, paint);
				return;
			}
			paint.setStyle(block.level() == 0 ? Paint.Style.FILL
					: Paint.Style.STROKE);
			paint.setStrokeWidth(dp);
			float radius = 2.5f * dp;
			// On the middle of the small letters.
			c.drawCircle(right - dir * (radius + 2 * dp),
					baseline - paint.getTextSize() * .3f, radius, paint);
		}
	}
}
