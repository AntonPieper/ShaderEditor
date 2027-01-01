package de.markusfisch.android.shadereditor.widget;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.text.Layout;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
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
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.AttrRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.widget.TextViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.shape.ShapeAppearanceModel;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.community.Address;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.community.SiteTrust;
import de.markusfisch.android.shadereditor.graphics.ProjectPicture;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender.Block;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender.Kind;
import de.markusfisch.android.shadereditor.markdown.MarkdownRender.Target;
import de.markusfisch.android.shadereditor.markdown.Traced;
import de.markusfisch.android.shadereditor.navigation.ImageDecode;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Said;

/**
 * A Markdown page, one row per block, so that only what shows is laid
 * out. A picture of the folder is read off the main thread at no more
 * than it shows, and never more than half the pictures kept; a picture
 * on the web stands as a row with its name and address until a tap on it
 * loads it, if the app may use the network; else the tap opens the browser.
 */
public final class MarkdownView extends RecyclerView {
	/**
	 * The files of the Markdown file's root, by their {@link
	 * de.markusfisch.android.shadereditor.project.ProjectPath}s in it.
	 */
	public interface Files {
		/** At most limit bytes of the file; called off the main thread. */
		byte[] read(@NonNull String path, int limit) throws IOException;

		/** Opens the file or folder, as its row does. */
		void open(@NonNull String path);
	}

	/** Hears a tap on the words of a block, beside its links. */
	public interface OnWords {
		/** at is the character tapped in the source block was read from. */
		void onWords(@NonNull Block block, int at);
	}

	/** Reads and parses a page; called off the main thread. */
	public interface Source {
		@NonNull
		MarkdownRender.Page read() throws IOException;
	}

	private static final int TEXT = 0;
	private static final int PICTURE = 1;
	private static final int RULE = 2;
	private static final int PICTURE_LIMIT = 8 << 20;
	private static final Executor READING = Executors.newSingleThreadExecutor();
	private static final Executor PARSING = Executors.newSingleThreadExecutor();
	// A server may hang for a while, which no other picture waits for.
	private static final Executor LOADING = Executors.newCachedThreadPool();
	// The files of the web pictures loaded last, for the page after a turn
	// of the phone; used on the main thread. Any one of them fits.
	private static final LruCache<String, byte[]> LOADED =
			new LruCache<>(PICTURE_LIMIT) {
		@Override
		protected int sizeOf(String address, byte[] bytes) {
			return bytes.length;
		}
	};
	// The addresses on their way, and the pages on a screen to tell when one
	// came; both used on the main thread.
	private static final Set<String> COMING = new HashSet<>();
	private static final Set<MarkdownView> PAGES = new HashSet<>();
	// Made at the first tap.
	private static Site site;

	private final Handler main = new Handler(Looper.getMainLooper());
	private final LruCache<String, Bitmap> pictures = new LruCache<>(
			(int) (Projects.usualMemory(getContext()) / 8)) {
		@Override
		protected int sizeOf(String key, Bitmap bitmap) {
			return bitmap.getByteCount();
		}
	};
	private final Set<String> unreadable = new HashSet<>();
	private final Set<String> reading = new HashSet<>();
	// Why web pictures did not load, by address.
	private final Map<String, String> failed = new HashMap<>();
	private final float dp = getResources().getDisplayMetrics().density;
	private final Rows rows = new Rows();
	private List<Block> blocks = new ArrayList<>();
	private Files files;
	@Nullable
	private OnWords onWords;
	// Said to a screen reader for a tap on words.
	private String does = "";
	private Runnable openAsText;
	private boolean cut;
	// A page that comes after a later one was asked for is not shown.
	private int asked;
	// Read on the reading thread: pictures queued for a page that is gone
	// are not read.
	private volatile boolean gone;
	// Where the next page shows, as the layout saved it.
	@Nullable
	private Parcelable place;
	// The file of the page.
	@Nullable
	private ProjectPath file;

	public MarkdownView(@NonNull Context context,
			@Nullable AttributeSet attrs) {
		super(context, attrs);
		setLayoutManager(new LinearLayoutManager(context));
		// A place restored waits for the page.
		rows.setStateRestorationPolicy(
				Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY);
		setAdapter(rows);
	}

	/** Let a tap on words be heard, which does does; set before load. */
	public void setOnWords(@NonNull String does, @NonNull OnWords onWords) {
		this.does = does;
		this.onWords = onWords;
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		gone = false;
		PAGES.add(this);
	}

	@Override
	protected void onDetachedFromWindow() {
		gone = true;
		PAGES.remove(this);
		super.onDetachedFromWindow();
	}

	/**
	 * Shows the page of file once source has read it, or why it cannot;
	 * openAsText is offered where the page is cut.
	 */
	public void load(@NonNull Source source, @NonNull ProjectPath file,
			@NonNull Files files, @NonNull Runnable openAsText) {
		int ask = ++asked;
		Context context = getContext();
		PARSING.execute(() -> {
			MarkdownRender.Page read;
			try {
				read = source.read();
			} catch (IOException | RuntimeException e) {
				// A provider that lost its grant says so in many ways.
				read = MarkdownRender.read(context.getString(
						R.string.file_cannot_open, file.getFileName(),
						SaidWords.of(context, Said.caught(e)))
						.getBytes(StandardCharsets.UTF_8), null);
			}
			MarkdownRender.Page page = read;
			main.post(() -> {
				if (ask == asked) {
					setPage(page, file, files, openAsText);
				}
			});
		});
	}

	/** The next page is filled shown as the layout saved it. */
	public void setPlace(@Nullable Parcelable place) {
		this.place = place;
	}

	/** Drops the page and its pictures: another may follow. */
	@SuppressLint("NotifyDataSetChanged")
	public void clear() {
		++asked;
		blocks = new ArrayList<>();
		cut = false;
		pictures.evictAll();
		unreadable.clear();
		failed.clear();
		rows.notifyDataSetChanged();
	}

	@SuppressLint("NotifyDataSetChanged")
	private void setPage(@NonNull MarkdownRender.Page page,
			@NonNull ProjectPath file, @NonNull Files files,
			@NonNull Runnable openAsText) {
		this.files = files;
		this.openAsText = openAsText;
		blocks = new ArrayList<>(page.blocks());
		if (blocks.isEmpty()) {
			blocks.add(MarkdownRender.blocks(
					getContext().getString(R.string.markdown_empty), null).get(0));
		}
		cut = page.cut();
		if (cut) {
			blocks.addAll(MarkdownRender.blocks("***", null));
		}
		// A new page: every row is another.
		rows.notifyDataSetChanged();
		if (place != null) {
			getLayoutManager().onRestoreInstanceState(place);
			place = null;
		} else if (this.file != null && !file.equals(this.file)) {
			// By a link of the page before, which was read further down.
			scrollToPosition(0);
		}
		this.file = file;
	}

	// The one place a tap on a picture goes.
	private void tapPicture(@NonNull Block block) {
		String path = block.source().path();
		URI address = block.source().web() && pictures.get(path) == null &&
				!unreadable.contains(path) && ContextCompat
				.checkSelfPermission(getContext(), Manifest.permission.INTERNET)
				== PackageManager.PERMISSION_GRANTED
				? Address.outside(path) : null;
		if (address == null) {
			go(block.link() != null ? block.link() : block.source());
		} else if (LOADED.get(path) != null) {
			// By a page that was left before it came.
			read(path, true);
		} else if (COMING.add(path)) {
			load(getContext().getApplicationContext().getResources(), path,
					address);
		}
	}

	// Goes on without the page, whose context it does not keep: the pages
	// shown when it ends are told, as the one after a turn of the phone.
	private static void load(@NonNull Resources resources,
			@NonNull String path, @NonNull URI address) {
		if (site == null) {
			site = new Site(null, null, null, new SiteTrust(resources));
		}
		Site from = site;
		tell(path, R.string.photo_loading);
		LOADING.execute(() -> {
			byte[] bytes = null;
			int why = R.string.nav_other_failed;
			try {
				bytes = from.fromAnywhere(address, PICTURE_LIMIT);
			} catch (Site.Failure e) {
				// One that is only slow has a connection, and is whole.
				if (!(e.getCause() instanceof SocketTimeoutException)) {
					why = SaidWords.why(e);
				}
			} catch (RuntimeException | OutOfMemoryError e) {
				// An address no connection can be made of, or no room.
			}
			byte[] loaded = bytes;
			int said = why;
			new Handler(Looper.getMainLooper()).post(() -> {
				COMING.remove(path);
				if (loaded != null) {
					LOADED.put(path, loaded);
				}
				tell(path, loaded != null ? 0 : said);
			});
		});
	}

	// said: that it loads, why it did not, or 0 where it is in LOADED.
	private static void tell(@NonNull String path, @StringRes int said) {
		for (MarkdownView page : PAGES) {
			if (!page.showPicture(path, true)) {
				continue;
			}
			page.failed.remove(path);
			if (said == 0) {
				page.read(path, true);
				continue;
			}
			// As it is encoded: decoded it could turn or part the words.
			URI address = URI.create(URI.create(path).toASCIIString());
			String name = address.getRawPath();
			name = name.substring(name.lastIndexOf('/') + 1);
			String words = page.getContext().getString(said,
					name.isEmpty() ? address.getHost() : name);
			if (!COMING.contains(path)) {
				page.failed.put(path, words);
			}
			page.announceForAccessibility(words);
		}
	}

	// Only its rows: others would bind and read again. One of the web
	// changes in place, under the finger or the screen reader's focus.
	private boolean showPicture(@NonNull String path, boolean web) {
		boolean has = false;
		for (int i = 0; i < blocks.size(); ++i) {
			Target source = blocks.get(i).source();
			if (source != null && source.web() == web &&
					source.path().equals(path)) {
				rows.notifyItemChanged(i, web ? path : null);
				has = true;
			}
		}
		return has;
	}

	private void go(@NonNull Target target) {
		if (!target.web()) {
			files.open(target.path());
			return;
		}
		try {
			getContext().startActivity(new Intent(Intent.ACTION_VIEW,
					Uri.parse(target.path()).normalizeScheme()));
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

	// The box a fence stands in, open where another piece of it goes on.
	private static void box(@NonNull TextView view, boolean before,
			boolean after) {
		float dp = view.getResources().getDisplayMetrics().density;
		float corner = 8 * dp;
		MaterialShapeDrawable box = new MaterialShapeDrawable(
				ShapeAppearanceModel.builder()
						.setTopLeftCornerSize(before ? 0 : corner)
						.setTopRightCornerSize(before ? 0 : corner)
						.setBottomLeftCornerSize(after ? 0 : corner)
						.setBottomRightCornerSize(after ? 0 : corner).build());
		box.setFillColor(ColorStateList.valueOf(MaterialColors.getColor(view,
				com.google.android.material.R.attr.colorSurface)));
		view.setBackground(box);
		int pad = Math.round(12 * dp);
		view.setPadding(pad, before ? 0 : pad, pad, after ? 0 : pad);
		// The text appearance gives every other row its face back.
		view.setTypeface(ShaderEditorApp.preferences.getFont());
	}

	/** Show code in view as a page shows the code of a fence. */
	static void showCode(@NonNull TextView view, @NonNull String code) {
		TypedValue appearance = new TypedValue();
		view.getContext().getTheme().resolveAttribute(com.google.android
				.material.R.attr.textAppearanceBodyMedium, appearance, true);
		TextViewCompat.setTextAppearance(view, appearance.resourceId);
		view.setTextColor(MaterialColors.getColor(view,
				com.google.android.material.R.attr.colorOnSurface));
		box(view, false, false);
		view.setText(code(view, code));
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
		// The pieces of a long fence stand as one box.
		if (code) {
			box(view, (level & 1) != 0, (level & 2) != 0);
		} else {
			view.setBackground(null);
			view.setPadding(0, 0, 0, 0);
		}
		ViewCompat.setAccessibilityHeading(view, kind == Kind.HEADING);
		CharSequence text = code ? code(view, block.text().text())
				: spans(block.text());
		if (kind == Kind.ITEM) {
			// The bullet or number is text, so that TalkBack reads it.
			String marker = (block.marker().isEmpty()
					? level == 0 ? "•" : "◦"
					: block.marker()) + "\u2002";
			int indent = Math.round(24 * dp * (level + 1));
			SpannableStringBuilder item = new SpannableStringBuilder(marker)
					.append(text);
			item.setSpan(new LeadingMarginSpan.Standard(Math.max(0, indent -
							Math.round(view.getPaint().measureText(marker))),
					indent), 0, item.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE);
			text = item;
		} else if (kind == Kind.QUOTE) {
			SpannableString quote = new SpannableString(text);
			quote.setSpan(new Stripe(), 0, quote.length(),
					Spanned.SPAN_INCLUSIVE_INCLUSIVE);
			text = quote;
		}
		view.setText(text);
		if (onWords != null) {
			hearWords(view, block, kind == Kind.ITEM
					? text.length() - block.text().text().length() : 0);
		}
	}

	// lead: the characters before the block's own, its bullet or number.
	@SuppressLint("ClickableViewAccessibility")
	private void hearWords(@NonNull TextView view, @NonNull Block block,
			int lead) {
		float[] touch = {-1, -1};
		view.setOnTouchListener((v, event) -> {
			touch[0] = event.getX();
			touch[1] = event.getY();
			return false;
		});
		view.setOnClickListener(v -> {
			// Without a touch, as from a screen reader: at its start.
			int offset = touch[0] < 0 ? 0
					: view.getOffsetForPosition(touch[0], touch[1]);
			touch[0] = -1;
			CharSequence shown = view.getText();
			if (shown instanceof Spanned spanned && spanned.getSpans(offset,
					offset, ClickableSpan.class).length > 0) {
				return;
			}
			Traced from = block.text().from();
			onWords.onWords(block, from.at(Math.max(0,
					Math.min(from.length(), offset - lead))));
		});
		ViewCompat.replaceAccessibilityAction(view, AccessibilityNodeInfoCompat
				.AccessibilityActionCompat.ACTION_CLICK, does, null);
	}

	// Code with tabs at the editor's width, each line wrapped two
	// characters further in than it starts.
	@NonNull
	private static CharSequence code(@NonNull TextView view,
			@NonNull String code) {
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
		TextView follow = (TextView) row.getChildAt(2);
		String path = block.source().path();
		boolean web = block.source().web();
		Bitmap bitmap = pictures.get(path);
		boolean byName = bitmap == null && (web || unreadable.contains(path));
		if (web && byName && !unreadable.contains(path) &&
				LOADED.get(path) != null) {
			read(path, true);
		}
		image.setVisibility(bitmap != null ? VISIBLE : GONE);
		named.setVisibility(byName ? VISIBLE : GONE);
		// A tap tries again, which leaves the link to a button of its own.
		boolean follows = byName && web && block.link() != null &&
				failed.containsKey(path) && !COMING.contains(path) &&
				!reading.contains(path) && !unreadable.contains(path);
		follow.setVisibility(follows ? VISIBLE : GONE);
		if (follows) {
			follow.setText(getContext().getString(
					R.string.a11y_reference_open, block.link().path()));
			follow.setOnClickListener(v -> go(block.link()));
		}
		named.setPadding(named.getPaddingLeft(), named.getPaddingTop(),
				named.getPaddingRight(), Math.round((follows ? 48 : 8) * dp));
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
			String state = !web ? null
					: COMING.contains(path) || reading.contains(path)
					? getContext().getString(R.string.photo_loading)
					: unreadable.contains(path)
					? getContext().getString(R.string.markdown_picture_unknown)
					: failed.get(path);
			SpannableString text = new SpannableString((alt.isEmpty()
					? getContext().getString(R.string.markdown_picture)
					: alt) + "\n" + path + (state != null ? "\n" + state : ""));
			int end = text.length() - (state != null ? state.length() + 1 : 0);
			text.setSpan(new ForegroundColorSpan(color(
							androidx.appcompat.R.attr.colorPrimary)),
					end - path.length(), end,
					Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			named.setText(text);
		} else {
			read(path, false);
		}
	}

	// web: one that is in LOADED.
	private void read(@NonNull String path, boolean web) {
		if (!reading.add(path)) {
			return;
		}
		DisplayMetrics metrics = getResources().getDisplayMetrics();
		int shown = getWidth() - getPaddingLeft() - getPaddingRight();
		shown = shown > 0 ? shown : metrics.widthPixels;
		// No more than it shows, and so that one picture always fits.
		int longest = Math.max(shown, metrics.heightPixels / 2);
		long pixels = Math.min((long) shown * metrics.heightPixels / 2,
				pictures.maxSize() / 8);
		Files from = files;
		byte[] loaded = web ? LOADED.get(path) : null;
		READING.execute(() -> {
			Bitmap bitmap = null;
			if (gone) {
				main.post(() -> reading.remove(path));
				return;
			}
			try {
				byte[] bytes = web ? loaded
						: from.read(path, PICTURE_LIMIT);
				BitmapFactory.Options options = new BitmapFactory.Options();
				options.inJustDecodeBounds = true;
				ProjectPicture.decode(bytes, options);
				options.inSampleSize = ImageDecode.whole(options.outWidth,
						options.outHeight, longest, pixels).sample();
				options.inJustDecodeBounds = false;
				bitmap = ProjectPicture.decode(bytes, options);
			} catch (IOException | RuntimeException | OutOfMemoryError e) {
				// Shown by its name and path.
			}
			Bitmap read = bitmap;
			main.post(() -> {
				reading.remove(path);
				if (web && read == null) {
					// The server may have the picture the next time.
					LOADED.remove(path);
				}
				// One of a page left is read again if a row asks for it.
				if (read != null && from == files) {
					pictures.put(path, read);
				} else if (from == files) {
					unreadable.add(path);
					if (web && !gone) {
						announceForAccessibility(getContext().getString(
								R.string.markdown_picture_unknown));
					}
				}
				showPicture(path, web);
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
		named.setGravity(Gravity.CENTER_VERTICAL);
		int pad = Math.round(16 * dp);
		named.setPadding(pad, Math.round(8 * dp), pad, Math.round(8 * dp));
		named.setCompoundDrawablePadding(pad);
		named.setCompoundDrawablesRelativeWithIntrinsicBounds(
				R.drawable.ic_image, 0, 0, 0);
		TextViewCompat.setCompoundDrawableTintList(named,
				ColorStateList.valueOf(color(
						com.google.android.material.R.attr.colorOnSurfaceVariant)));
		MaterialShapeDrawable box = new MaterialShapeDrawable(
				ShapeAppearanceModel.builder().setAllCornerSizes(12 * dp)
						.build());
		box.setFillColor(ColorStateList.valueOf(0));
		box.setStroke(dp, color(
				com.google.android.material.R.attr.colorOutlineVariant));
		named.setBackground(box);
		row.addView(named, new ViewGroup.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT));
		// At the foot of the box, under its words.
		MaterialButton follow = new MaterialButton(context, null,
				androidx.appcompat.R.attr.borderlessButtonStyle);
		follow.setMaxLines(1);
		follow.setEllipsize(TextUtils.TruncateAt.MIDDLE);
		follow.setMinHeight(Math.round(48 * dp));
		FrameLayout.LayoutParams foot = new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.WRAP_CONTENT,
				ViewGroup.LayoutParams.WRAP_CONTENT,
				Gravity.BOTTOM | Gravity.START);
		foot.setMarginStart(Math.round(44 * dp));
		row.addView(follow, foot);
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
					: block.kind() == Kind.CODE && (block.level() & 2) != 0 ? 0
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
				text.setBackground(null);
				text.setPadding(0, 0, 0, 0);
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

	// The stripe beside a quote.
	private final class Stripe implements LeadingMarginSpan {
		private final Paint paint = new Paint();

		Stripe() {
			paint.setColor(color(
					com.google.android.material.R.attr.colorOutline));
		}

		@Override
		public int getLeadingMargin(boolean first) {
			return Math.round(16 * dp);
		}

		@Override
		public void drawLeadingMargin(@NonNull Canvas c, @NonNull Paint p,
				int x, int dir, int top, int baseline, int bottom,
				@NonNull CharSequence text, int start, int end,
				boolean first, @NonNull Layout layout) {
			c.drawRect(x, top, x + dir * 3 * dp, bottom, paint);
		}
	}
}
