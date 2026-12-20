package de.markusfisch.android.shadereditor.adapter;

import static androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK;

import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.text.SpannableString;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.util.LruCache;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.core.widget.TextViewCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.graphics.PictureSize;
import de.markusfisch.android.shadereditor.navigation.Finding;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.PathName;
import de.markusfisch.android.shadereditor.navigation.PathText;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.widget.FileNameView;

public class NavigationAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
	public interface Listener {
		void onTap(@NonNull Item item);

		void onLongPress(@NonNull Item item, @NonNull View view);

		void onNewShader();

		void onShowExamples();

		void onNotice(@NonNull Notice.Action action);
	}

	/**
	 * The images rows stand for, read small while the rows are shown.
	 */
	public interface Images {
		/** The image of row read small, or null while it is not. */
		@Nullable
		Bitmap image(@NonNull Row row);

		/** The format and size of the image of row, as its line, or null. */
		@Nullable
		String size(@NonNull Row row);

		/** What the row is, with the size of its image, or null. */
		@Nullable
		String spoken(@NonNull Row row);

		/** Read the image of row small; ready is called when it is. */
		void want(@NonNull Row row, @NonNull Runnable ready);

		/** The row is not shown anymore. */
		void unwant(@NonNull Row row);
	}

	private static final int HEADING = 0;
	private static final int ROW = 1;
	private static final int EMPTY = 2;
	private static final int NOTICE = 3;
	private static final int INTRO = 4;

	private final Listener listener;
	@Nullable
	private Images images;
	private final LruCache<byte[], Bitmap> bitmaps;
	private List<Item> items = List.of();
	private boolean empty;
	private Notice notice;
	private int noticeAt;
	@Nullable
	private String query;

	public NavigationAdapter(@NonNull LruCache<byte[], Bitmap> bitmaps,
			@NonNull Listener listener) {
		this.bitmaps = bitmaps;
		this.listener = listener;
	}

	/**
	 * Decoded thumbnails by their bytes, for the lists that share it.
	 * Bounded like {@code ImageFaces.KEPT}: on API 23 bitmaps take the
	 * Java heap, and a library can have hundreds of pictures.
	 */
	@NonNull
	public static LruCache<byte[], Bitmap> bitmaps() {
		return new LruCache<>(4 << 20) {
			@Override
			protected int sizeOf(byte[] png, Bitmap bitmap) {
				return bitmap.getByteCount();
			}
		};
	}

	/** Takes what reads the images rows stand for. */
	public void setImages(@Nullable Images images) {
		this.images = images;
	}

	@Override
	public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
		if (holder instanceof RowHolder row && row.item != null &&
				row.item.row().picture().own() && images != null) {
			images.unwant(row.item.row());
		}
	}

	/** Takes what the lines of the rows set next were found by, or null. */
	public void setQuery(@Nullable String query) {
		this.query = query;
	}

	/**
	 * @param empty  whether to say that there is nothing, when there is
	 *               nothing to show and no notice
	 * @param notice what stands under the rows shown, or null
	 */
	public void setItems(@NonNull List<Item> items, boolean empty,
			Notice notice) {
		// Only the notice is another: its row stays where it is, and so
		// does a screen reader's focus on it.
		boolean stays = this.notice != null && notice != null &&
				!notice.equals(this.notice) && items.equals(this.items);
		boolean ended = stays && (this.notice.kind() == Notice.Kind.READING ||
				notice.kind() == Notice.Kind.SEARCH_STOPPED);
		this.items = items;
		this.notice = notice;
		noticeAt = noticeAt(items);
		this.empty = empty && items.isEmpty() && notice == null;
		if (stays) {
			// A payload keeps the view.
			notifyItemChanged(noticeAt, ended);
		} else {
			notifyDataSetChanged();
		}
	}

	// Under the rows, over Show more: seen where the rows shown end.
	static int noticeAt(@NonNull List<Item> items) {
		int last = items.size() - 1;
		Row row = last >= 0 ? items.get(last).row() : null;
		return row != null && row.kind() == Row.Kind.MORE ? last : last + 1;
	}

	/** The position of the selected row, or -1. */
	public int getSelectedPosition() {
		for (int i = 0, size = empty ? 0 : items.size(); i < size; ++i) {
			if (items.get(i).selected()) {
				return i;
			}
		}
		return -1;
	}

	/** The position of the heading over position, or position. */
	public int getHeadingPosition(int position) {
		for (int i = position; i >= 0; --i) {
			if (items.get(i).row() == null) {
				return i;
			}
		}
		return position;
	}

	@Override
	public int getItemCount() {
		return empty ? 1 : items.size() + (notice != null ? 1 : 0);
	}

	@Override
	public int getItemViewType(int position) {
		if (empty) {
			return EMPTY;
		} else if (notice != null && position == noticeAt) {
			return NOTICE;
		}
		Item item = item(position);
		return item.tap() == Tap.READ_README
				? INTRO
				: item.row() == null ? HEADING : ROW;
	}

	@NonNull
	@Override
	public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent,
			int viewType) {
		LayoutInflater inflater = LayoutInflater.from(parent.getContext());
		if (viewType == EMPTY) {
			View view = inflater.inflate(R.layout.row_navigation_empty,
					parent, false);
			view.findViewById(R.id.navigation_empty_new).setOnClickListener(
					v -> listener.onNewShader());
			view.findViewById(R.id.navigation_empty_examples)
					.setOnClickListener(v -> listener.onShowExamples());
			return new RecyclerView.ViewHolder(view) {
			};
		}
		if (viewType == NOTICE) {
			return new NoticeHolder(inflater.inflate(
					R.layout.row_navigation_notice, parent, false));
		}
		if (viewType == INTRO) {
			return new IntroHolder(inflater.inflate(
					R.layout.row_navigation_intro, parent, false));
		}
		if (viewType == HEADING) {
			return new HeadingHolder(inflater.inflate(
					R.layout.row_navigation_heading, parent, false));
		}
		return new RowHolder(inflater.inflate(
				R.layout.row_navigation, parent, false));
	}

	// What reading came to is said where its row stands.
	@Override
	public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder,
			int position, @NonNull List<Object> payloads) {
		onBindViewHolder(holder, position);
		if (payloads.contains(true) &&
				holder instanceof NoticeHolder noticeHolder) {
			// Once the list has the row back: while it is bound it has no
			// parent, and what it says then reaches nobody.
			holder.itemView.post(noticeHolder::say);
		}
	}

	@Override
	public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder,
			int position) {
		if (holder instanceof NoticeHolder noticeHolder) {
			noticeHolder.bind(notice);
		} else if (holder instanceof RowHolder rowHolder) {
			rowHolder.bind(item(position));
		} else if (holder instanceof HeadingHolder headingHolder) {
			headingHolder.line.setVisibility(position > 0
					? View.VISIBLE
					: View.GONE);
			headingHolder.heading.setText(items.get(position).heading());
		} else if (holder instanceof IntroHolder introHolder) {
			introHolder.text.setText(items.get(position).heading());
			introHolder.read.setOnClickListener(v ->
					listener.onTap(items.get(position)));
		}
	}

	private static final class IntroHolder extends RecyclerView.ViewHolder {
		private final TextView text;
		private final View read;

		private IntroHolder(@NonNull View view) {
			super(view);
			text = view.findViewById(R.id.navigation_intro);
			read = view.findViewById(R.id.navigation_read_readme);
		}
	}

	private Item item(int position) {
		return items.get(notice != null && position > noticeAt
				? position - 1
				: position);
	}

	private static final class HeadingHolder extends RecyclerView.ViewHolder {
		private final View line;
		private final TextView heading;

		private HeadingHolder(@NonNull View view) {
			super(view);
			line = view.findViewById(R.id.navigation_heading_line);
			heading = view.findViewById(R.id.navigation_heading);
		}
	}

	private final class NoticeHolder extends RecyclerView.ViewHolder {
		private final View progress;
		private final TextView title;
		private final TextView reason;
		private final TextView main;
		private final TextView action;

		private NoticeHolder(@NonNull View view) {
			super(view);
			progress = view.findViewById(R.id.navigation_notice_progress);
			title = view.findViewById(R.id.navigation_notice_title);
			reason = view.findViewById(R.id.navigation_notice_reason);
			main = view.findViewById(R.id.navigation_notice_main);
			action = view.findViewById(R.id.navigation_notice_action);
			ViewCompat.setScreenReaderFocusable(view, true);
		}

		private void say() {
			itemView.announceForAccessibility(reason.length() > 0
					? title.getText() + ", " + reason.getText()
					: title.getText());
		}

		private void bind(@NonNull Notice notice) {
			Notice.Kind kind = notice.kind();
			boolean reading = kind == Notice.Kind.READING;
			progress.setVisibility(reading || kind == Notice.Kind.SEARCHING
					? View.VISIBLE
					: View.GONE);
			// The spinner has no text to read.
			itemView.setContentDescription(reading &&
					notice.reason() == null
					? itemView.getContext().getString(R.string.nav_reading)
					: null);
			int text = switch (kind) {
				case STOPPED -> R.string.nav_stopped;
				case EMPTY -> R.string.nav_empty_folder;
				case NO_SHADERS -> R.string.nav_library_empty;
				case FAILED -> R.string.nav_cannot_read;
				case LOST_FOLDER -> R.string.nav_lost_folder;
				case LOST_FILE -> R.string.nav_lost_file;
				case SEARCHING -> R.string.nav_searching;
				case SEARCH_STOPPED -> R.string.nav_search_stopped;
				default -> 0;
			};
			title.setVisibility(text != 0 ? View.VISIBLE : View.GONE);
			if (text != 0) {
				title.setText(text);
			}
			reason.setVisibility(notice.reason() != null
					? View.VISIBLE
					: View.GONE);
			reason.setText(notice.reason());
			// Choosing again is the one main way out; the other is beside.
			List<Notice.Action> actions = notice.actions();
			main.setVisibility(View.GONE);
			action.setVisibility(View.GONE);
			for (Notice.Action way : actions) {
				TextView button = way == Notice.Action.CHOOSE_AGAIN ||
						way == Notice.Action.NEW_SHADER
						? main
						: action;
				button.setVisibility(View.VISIBLE);
				button.setText(itemView.getContext().getString(switch (way) {
					case STOP -> R.string.nav_stop;
					case SEARCH_ALL -> R.string.nav_search_all;
					case TRY_AGAIN -> R.string.nav_try_again;
					case CHOOSE_AGAIN -> kind == Notice.Kind.LOST_FILE
							? R.string.nav_choose_file_again
							: R.string.nav_choose_folder_again;
					case REMOVE -> R.string.nav_remove_from_list;
					case NEW_SHADER -> R.string.add_shader;
					case EXAMPLES -> R.string.load_sample;
				}, notice.label()));
				button.setOnClickListener(v -> listener.onNotice(way));
			}
			// Read as one thing, and a double tap on it takes its one way.
			boolean one = actions.size() == 1;
			ViewCompat.replaceAccessibilityAction(itemView, ACTION_CLICK,
					one ? action.getText() : null,
					one ? (v, arguments) -> action.performClick() : null);
			action.setImportantForAccessibility(one
					? View.IMPORTANT_FOR_ACCESSIBILITY_NO
					: View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
		}
	}

	private final class RowHolder extends RecyclerView.ViewHolder {
		private final ImageView picture;
		private final View frame;
		private final View folderMark;
		private final FileNameView name;
		private final TextView detail;
		private final View unsaved;
		private final View outside;
		private final View wallpaper;
		private final View readOnly;
		private final View running;
		private final View enters;
		private Item item;

		private RowHolder(@NonNull View view) {
			super(view);
			picture = view.findViewById(R.id.navigation_picture);
			picture.setClipToOutline(true);
			frame = view.findViewById(R.id.navigation_tile);
			folderMark = view.findViewById(R.id.navigation_folder_mark);
			name = view.findViewById(R.id.navigation_name);
			detail = view.findViewById(R.id.navigation_detail);
			unsaved = view.findViewById(R.id.navigation_unsaved);
			outside = view.findViewById(R.id.navigation_outside);
			wallpaper = view.findViewById(R.id.navigation_wallpaper);
			readOnly = view.findViewById(R.id.navigation_read_only_mark);
			running = view.findViewById(R.id.navigation_running);
			enters = view.findViewById(R.id.navigation_enters);
			view.setOnClickListener(v -> listener.onTap(item));
			view.setOnLongClickListener(v -> {
				listener.onLongPress(item, v);
				return true;
			});
		}

		private void bind(@NonNull Item item) {
			this.item = item;
			Row row = item.row();
			itemView.setSelected(item.selected());
			// TalkBack says that a row that does nothing is disabled, and
			// offers a long press only where there is a menu.
			itemView.setEnabled(item.tap() != Tap.NOTHING);
			itemView.setLongClickable(!row.actions().isEmpty());
			// Two lines or a 40 dp tile: a picture or an empty frame.
			Row.Picture face = row.picture();
			boolean tile = face.png() != null || face.resource() != 0 ||
					face.own() || face.frame();
			itemView.setMinimumHeight(itemView.getResources()
					.getDimensionPixelSize(row.detail() == null && !tile
							? R.dimen.se_row_height
							: R.dimen.se_row_height_two_line));
			bindPicture(item, row.picture());
			// Its place stays, so that the text lines up with the names.
			frame.setVisibility(row.kind() == Row.Kind.MORE
					? View.INVISIBLE
					: View.VISIBLE);
			// Beside the name when there is a second line, else centred.
			LinearLayout.LayoutParams place =
					(LinearLayout.LayoutParams) frame.getLayoutParams();
			place.gravity = row.detail() == null
					? Gravity.CENTER_VERTICAL
					: Gravity.TOP;
			place.topMargin = row.detail() == null
					? 0
					: itemView.getResources().getDimensionPixelSize(
							R.dimen.se_row_padding_vertical);
			bindName(item, row);
			// The scale's medium weight for the selected row.
			TextViewCompat.setTextAppearance(name, item.selected()
					? com.google.android.material.R.style.TextAppearance_Material3_TitleMedium
					: com.google.android.material.R.style.TextAppearance_Material3_BodyLarge);
			name.setTextColor(color(item, R.color.navigation_row_text));
			// An image without a line of its own, such as its role in
			// the running shader, says its format and size once read.
			String size = row.picture().own() && images != null &&
					row.detail() == null
					? images.size(row)
					: null;
			String line = size != null ? size : row.detail();
			// The whole path of a row found, with what it was found by
			// marked.
			int at = query != null && line != null
					? Finding.at(line, query)
					: -1;
			detail.setMaxLines(at > -1 ? Integer.MAX_VALUE : 2);
			detail.setText(at > -1 ? marked(line, at) : line);
			detail.setVisibility(line == null ? View.GONE : View.VISIBLE);
			// What cannot be opened is dimmed, its picture and marks too.
			ViewGroup parts = (ViewGroup) itemView;
			for (int i = 0; i < parts.getChildCount(); ++i) {
				parts.getChildAt(i).setAlpha(row.picture().dim() ? 0.38f : 1f);
			}
			unsaved.setVisibility(visibleIf(item, Row.Mark.UNSAVED));
			outside.setVisibility(visibleIf(item, Row.Mark.CHANGED_OUTSIDE));
			wallpaper.setVisibility(visibleIf(item, Row.Mark.WALLPAPER));
			readOnly.setVisibility(visibleIf(item, Row.Mark.READ_ONLY));
			running.setVisibility(visibleIf(item, Row.Mark.RUNNING));
			enters.setVisibility(row.enters() != null
					? View.VISIBLE
					: View.GONE);
		}

		// A name on one line, cut in its middle where it does not fit. The
		// name of a file listed from deeper down is its path from here: the
		// part that tells it bright, the rest dim, on as many lines as it
		// needs and never cut. What a search found in a name is marked.
		private void bindName(@NonNull Item item, @NonNull Row row) {
			String shown = row.name();
			boolean file = row.kind() != Row.Kind.FOLDER &&
					row.kind() != Row.Kind.MORE;
			boolean path = file && PathName.is(shown);
			int at = file && query != null && row.detail() == null
					? Finding.at(shown, query)
					: -1;
			name.setMaxLines(path ? Integer.MAX_VALUE : 1);
			if (!path && at < 0) {
				name.setName(shown);
				return;
			}
			// A path in reading order, whichever the names are in.
			String line = path ? PathText.embed(shown) : shown;
			SpannableString text = new SpannableString(line);
			if (path) {
				ColorStateList marks = color(item, R.color.navigation_row_mark);
				int dim = marks.getColorForState(itemView.getDrawableState(),
						marks.getDefaultColor());
				int start = PathName.start(shown);
				int end = PathName.end(shown);
				if (start > 0) {
					text.setSpan(new ForegroundColorSpan(dim), 0,
							PathText.shift(shown, start), 0);
				}
				if (end < shown.length()) {
					text.setSpan(new ForegroundColorSpan(dim),
							PathText.shift(shown, end), line.length(), 0);
				}
			}
			if (at > -1) {
				int from = path ? PathText.shift(shown, at) : at;
				int to = path ? PathText.shift(shown, at + query.length())
						: at + query.length();
				text.setSpan(highlight(), from, to, 0);
			}
			name.setText(text);
		}

		@NonNull
		private BackgroundColorSpan highlight() {
			return new BackgroundColorSpan(ColorUtils.setAlphaComponent(
					MaterialColors.getColor(detail,
							androidx.appcompat.R.attr.colorPrimary), 0x4d));
		}

		@NonNull
		private CharSequence marked(@NonNull String line, int at) {
			SpannableString marked = new SpannableString(line);
			marked.setSpan(highlight(), at, at + query.length(), 0);
			return marked;
		}

		private void bindPicture(@NonNull Item item,
				@NonNull Row.Picture picture) {
			folderMark.setVisibility(View.GONE);
			byte[] png = picture.png();
			Bitmap bitmap = png != null && png.length > 0 ? decode(png) : null;
			Row row = item.row();
			String spoken = spoken(picture.spoken());
			if (picture.own() && images != null) {
				bitmap = images.image(row);
				if (bitmap == null) {
					images.want(row, () -> {
						if (this.item == item) {
							bind(item);
						}
					});
				} else {
					String said = images.spoken(row);
					spoken = said != null ? said : spoken;
				}
			}
			// What the row is, said with its name and line.
			this.picture.setImportantForAccessibility(spoken != null
					? View.IMPORTANT_FOR_ACCESSIBILITY_YES
					: View.IMPORTANT_FOR_ACCESSIBILITY_NO);
			this.picture.setContentDescription(spoken);
			if (picture.frame()) {
				// The empty place of a shader's picture: nothing in it.
				this.picture.setBackgroundResource(
						R.drawable.picture_empty_frame);
				ImageViewCompat.setImageTintList(this.picture, null);
				this.picture.setImageDrawable(null);
				return;
			}
			int icon = switch (picture.icon()) {
				case EXAMPLES -> R.drawable.ic_book_2;
				case FOLDER -> R.drawable.ic_folder;
				case ELSEWHERE -> R.drawable.ic_folder_open;
				case IMAGE -> R.drawable.ic_image;
				case CODE -> R.drawable.ic_code;
				case SETTINGS -> R.drawable.ic_tune;
				case DATA -> R.drawable.ic_data_object;
				case NOTES -> R.drawable.ic_description;
				case FILE -> R.drawable.ic_draft;
				case WARNING -> R.drawable.ic_warning;
			};
			boolean isIcon = bitmap == null && picture.resource() == 0;
			// A folder that shows a picture is told from a file by its mark;
			// without one its icon says it.
			folderMark.setVisibility(row.kind() == Row.Kind.FOLDER && !isIcon
					? View.VISIBLE
					: View.GONE);
			this.picture.setBackgroundResource(isIcon
					? 0
					: R.drawable.picture_placeholder);
			this.picture.setScaleType(isIcon
					? ImageView.ScaleType.CENTER
					: ImageView.ScaleType.CENTER_CROP);
			ImageViewCompat.setImageTintList(this.picture, isIcon
					? color(item, R.color.navigation_row_mark)
					: null);
			if (bitmap != null) {
				this.picture.setImageBitmap(bitmap);
			} else if (picture.resource() != 0) {
				this.picture.setImageResource(picture.resource());
			} else {
				this.picture.setImageResource(icon);
			}
		}

		// What starts something else stands out, as a button does.
		private ColorStateList color(@NonNull Item item, int color) {
			return item.tap() == Tap.ELSEWHERE
					? MaterialColors.getColorStateList(itemView.getContext(),
							androidx.appcompat.R.attr.colorPrimary,
							ColorStateList.valueOf(0))
					: AppCompatResources.getColorStateList(
							itemView.getContext(), color);
		}

		@Nullable
		private String spoken(@NonNull Row.Picture.Spoken spoken) {
			int id = switch (spoken) {
				case NONE -> 0;
				case FOLDER -> R.string.nav_kind_folder;
				case SHADER -> R.string.nav_kind_shader;
				case SHADER_NOT_RUN -> R.string.nav_kind_shader_not_run;
				case SHADER_FAILED -> R.string.nav_kind_shader_failed;
				case PASS -> R.string.nav_kind_pass;
				case IMAGE -> R.string.nav_kind_image;
				case INCLUDE -> R.string.nav_kind_include;
				case SETTINGS -> R.string.nav_kind_settings;
				case JSON -> R.string.nav_kind_json;
				case MARKDOWN -> R.string.nav_kind_markdown;
				case OTHER_LANGUAGE -> R.string.nav_kind_other_language;
				case FILE -> R.string.nav_kind_file;
				case CANNOT_OPEN -> R.string.nav_kind_cannot_open;
			};
			return id != 0 ? itemView.getContext().getString(id) : null;
		}

		private Bitmap decode(@NonNull byte[] png) {
			Bitmap bitmap = bitmaps.get(png);
			if (bitmap == null) {
				// At the size the place shows, as a row's 40 dp.
				bitmap = PictureSize.decode(png, Math.max(
						this.picture.getWidth(), itemView.getResources()
								.getDimensionPixelSize(R.dimen.se_thumbnail)));
				if (bitmap != null) {
					bitmaps.put(png, bitmap);
				}
			}
			return bitmap;
		}
	}

	private static int visibleIf(@NonNull Item item, @NonNull Row.Mark mark) {
		return item.marks().contains(mark) ? View.VISIBLE : View.GONE;
	}
}
