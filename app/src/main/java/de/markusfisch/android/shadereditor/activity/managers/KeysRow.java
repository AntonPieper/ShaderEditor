package de.markusfisch.android.shadereditor.activity.managers;

import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;

import java.util.LinkedHashMap;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.adapter.CompletionsAdapter;
import de.markusfisch.android.shadereditor.widget.FittingLinearLayout;
import de.markusfisch.android.shadereditor.widget.MarkdownKeys;
import de.markusfisch.android.shadereditor.widget.PictureKey;

/**
 * How what stands in the row at the keyboard shares its width, found while
 * the row is measured, so that nothing is shown at a size that is taken back
 * at once. The tools at both ends keep theirs. What acts keeps its word as
 * long as there is room, then its sign alone; what explains is cut; the
 * signs keep one and a half of them in sight and scroll. Where even that has
 * no room, the picture's key goes.
 */
final class KeysRow implements FittingLinearLayout.Fit {
	// What gives way in turn: the icons, the word of Add library, which is
	// long in some languages, Look up, which a long press has too, and the
	// words. Open is never lost.
	private static final int ICONS = 0;
	private static final int WORDS = 1;
	private static final int PLUS = 2;
	private static final int NO_LOOK_UP = 3;
	private static final int SIGNS = 4;

	private record Face(@Nullable CharSequence word, @Nullable Drawable icon,
			@Nullable CharSequence shortWord, int gap) {
	}

	private final FittingLinearLayout row;
	private final CompletionsAdapter adapter;
	private final View middle;
	private final View picture;
	private final View reference;
	private final MaterialButton addLibrary;
	private final MaterialButton lookUp;
	private final MaterialButton open;
	private final PictureKey pictureKey;
	private final View commentLines;
	private final View commentTools;
	private final MarkdownKeys commentKeys;
	private final Map<MaterialButton, Face> actions = new LinkedHashMap<>();
	private final int min;
	private final int max;
	private final int widest;
	private final int tools;
	private final int widestTool;
	private int signs;
	private boolean words;
	@Nullable
	private TextView info;
	@NonNull
	private String form = "";

	KeysRow(@NonNull FittingLinearLayout row,
			@NonNull CompletionsAdapter adapter,
			@NonNull MarkdownKeys commentKeys) {
		this.row = row;
		this.commentKeys = commentKeys;
		this.adapter = adapter;
		Resources resources = row.getResources();
		min = resources.getDimensionPixelSize(R.dimen.se_key_min_width);
		max = resources.getDimensionPixelSize(R.dimen.se_key_height);
		widest = resources.getDimensionPixelSize(
				R.dimen.strip_word_max_width);
		widestTool = resources.getDimensionPixelSize(R.dimen.se_tap_target);
		tools = 2 * resources.getDimensionPixelSize(R.dimen.tool_width) +
				resources.getDimensionPixelSize(R.dimen.typing_row) +
				2 * row.findViewById(R.id.tool_divider)
						.getLayoutParams().width;
		middle = row.findViewById(R.id.completions);
		picture = row.findViewById(R.id.reference_picture);
		reference = row.findViewById(R.id.reference);
		addLibrary = row.findViewById(R.id.add_library);
		lookUp = row.findViewById(R.id.reference_look_up);
		open = row.findViewById(R.id.reference_open);
		pictureKey = row.findViewById(R.id.tool_picture);
		commentLines = row.findViewById(R.id.comment_lines);
		commentTools = row.findViewById(R.id.comment_tools);
		for (int id : new int[]{R.id.reference_replace, R.id.reference_show,
				R.id.reference_look_up, R.id.reference_open, R.id.name_action,
				R.id.insert_semicolon, R.id.tune, R.id.add_library,
				R.id.comment_lines}) {
			MaterialButton button = row.findViewById(id);
			// Not the 320dp of the theme: the room of the row says it.
			button.setMaxWidth(Integer.MAX_VALUE);
			setFace(button, button.getText(), button.getIcon());
		}
		// The sign itself says it where the words have no room.
		MaterialButton semicolon = row.findViewById(R.id.insert_semicolon);
		actions.put(semicolon, new Face(semicolon.getText(), null, "+ ;", 0));
		MaterialButton lines = row.findViewById(R.id.comment_lines);
		actions.put(lines, new Face(lines.getText(), null, lines.getText(),
				0));
		row.setFits(this);
	}

	/** Take what button says and shows with all the room it wants. */
	void setFace(@NonNull MaterialButton button, @Nullable CharSequence word,
			@Nullable Drawable icon) {
		Face before = actions.get(button);
		int gap = before != null ? before.gap() : button.getIconPadding();
		// What stays with its word at any width keeps doing so.
		actions.put(button, new Face(word, icon, before != null &&
				before.shortWord() != null ? word : null, gap));
		row.requestLayout();
	}

	/** Take how many signs the row has in all, and whether words. */
	void setSigns(int count, boolean words) {
		this.words = words;
		if (count != signs) {
			signs = count;
			row.requestLayout();
		}
	}

	/** Take what explains, form in info, or none for null. */
	void setInfo(@Nullable TextView info, @NonNull String form) {
		if (info == this.info && form.equals(this.form)) {
			return;
		}
		this.info = info;
		this.form = form;
		row.requestLayout();
	}

	@Override
	public boolean fit(@NonNull FittingLinearLayout layout) {
		int width = layout.getMeasuredWidth() - layout.getPaddingLeft() -
				layout.getPaddingRight();
		if (width <= 0) {
			return false;
		}
		// From the row with its tools alone, so that no sign changes its
		// width as other things come and go.
		int key = StripKeys.width(width - tools - pictureKey.place(), signs,
				min, max);
		adapter.setKeyWidth(key);
		int room = width;
		for (int id : new int[]{R.id.tool_undo, R.id.tool_more,
				R.id.tool_divider, R.id.tool_redo,
				R.id.tool_sound, R.id.tool_end}) {
			View tool = row.findViewById(id);
			if (tool.getVisibility() == View.VISIBLE) {
				room -= outer(tool, tool.getMeasuredWidth());
			}
		}
		boolean refers = reference.getVisibility() == View.VISIBLE;
		int least = !refers ? key * 3 / 2
				: picture.getVisibility() == View.VISIBLE
				? outer(picture, picture.getLayoutParams().width) : 0;
		boolean changed = false;
		// The tools for lines stand whole: where there is no room for them,
		// what they can do without leaves.
		if (commentTools.getVisibility() == View.VISIBLE &&
				commentKeys.holdsLines() && width - tools - wide(SIGNS) <
				commentKeys.count() * widestTool) {
			for (int id : new int[]{R.id.tool_more, R.id.tool_divider,
					R.id.tool_end}) {
				View tool = row.findViewById(id);
				if (tool.getVisibility() == View.VISIBLE) {
					tool.setVisibility(View.GONE);
					changed = true;
				}
			}
		}
		if (commentTools.getVisibility() == View.VISIBLE) {
			int free = width - wide(SIGNS) - (commentKeys.holdsLines() &&
					row.findViewById(R.id.tool_more).getVisibility() ==
							View.GONE
					? 2 * row.getResources().getDimensionPixelSize(
							R.dimen.tool_width)
					: tools);
			changed |= commentKeys.setWidth(StripKeys.width(free,
					commentKeys.count(), min, widestTool));
		}
		if (pictureKey.isWanted()) {
			int own = pictureKey.width();
			// In a comment it makes room for the tools, and also while the
			// lines show, so that the key of those keeps its place.
			boolean fits = commentLines.getVisibility() != View.VISIBLE &&
					wide(SIGNS) + least + own <= room;
			if (fits != (pictureKey.getVisibility() == View.VISIBLE)) {
				pictureKey.setVisibility(fits ? View.VISIBLE : View.GONE);
				changed = true;
			}
			room -= fits ? own : 0;
		}
		int step = ICONS;
		while (step < SIGNS && wide(step) + least > room) {
			++step;
		}
		for (Map.Entry<MaterialButton, Face> action : actions.entrySet()) {
			changed |= show(action.getKey(), action.getValue(), step);
		}
		room -= wide(step);
		if (info != null) {
			// Two signs and a half stay beside what explains.
			int wanted = (int) Math.ceil(info.getPaint().measureText(form)) +
					info.getPaddingLeft() + info.getPaddingRight();
			int given = Math.max(0, Math.min(wanted, room - key * 5 / 2));
			changed |= setWidth(info, given);
			room -= given;
		}
		if (!refers) {
			adapter.setMaxWidth(Math.max(key, Math.min(widest, room)));
			int items = adapter.getItemCount();
			int gap = words ? 0
					: StripKeys.halfKey(room, items * key, key);
			var params = (LinearLayout.LayoutParams) middle.getLayoutParams();
			if (params.rightMargin != gap) {
				params.rightMargin = gap;
				middle.setLayoutParams(params);
				changed = true;
			}
		}
		return changed;
	}

	private boolean offers(@NonNull MaterialButton button) {
		return button.getVisibility() == View.VISIBLE &&
				(button.getParent() != reference ||
						reference.getVisibility() == View.VISIBLE) ||
				button == lookUp && lookUp.hasOnClickListeners() &&
						reference.getVisibility() == View.VISIBLE;
	}

	private boolean leaves(@NonNull MaterialButton button, int step) {
		return button == lookUp && step >= NO_LOOK_UP &&
				open.getVisibility() == View.VISIBLE;
	}

	private static boolean hasWord(@NonNull MaterialButton button, int step) {
		return step < SIGNS && (button.getId() != R.id.add_library ||
				step < PLUS);
	}

	private int wide(int step) {
		int all = 0;
		for (Map.Entry<MaterialButton, Face> action : actions.entrySet()) {
			MaterialButton button = action.getKey();
			if (!offers(button) || leaves(button, step)) {
				continue;
			}
			Face face = action.getValue();
			CharSequence word = word(button, face, step);
			boolean icon = icon(button, face, step);
			all += Math.max(button.getMinWidth(), button.getPaddingLeft() +
					button.getPaddingRight() + (word == null ? 0 : (int)
					Math.ceil(button.getPaint().measureText(
							word.toString()))) + (icon ? button.getIconSize() +
					(word == null ? 0 : face.gap()) : 0));
		}
		return all;
	}

	@Nullable
	private static CharSequence word(@NonNull MaterialButton button,
			@NonNull Face face, int step) {
		return hasWord(button, step) ? face.word() : face.shortWord();
	}

	private static boolean icon(@NonNull MaterialButton button,
			@NonNull Face face, int step) {
		return face.icon() != null &&
				(step == ICONS || !hasWord(button, step));
	}

	private boolean show(@NonNull MaterialButton button, @NonNull Face face,
			int step) {
		if (!offers(button)) {
			return false;
		}
		boolean changed = false;
		int visibility = leaves(button, step) ? View.GONE : View.VISIBLE;
		if (button.getVisibility() != visibility) {
			button.setVisibility(visibility);
			changed = true;
		}
		CharSequence word = word(button, face, step);
		Drawable icon = icon(button, face, step) ? face.icon() : null;
		if (!(word == null ? "" : word.toString()).contentEquals(
				button.getText())) {
			button.setText(word);
			changed = true;
		}
		// The button counts it with its icon alone as well.
		button.setIconPadding(word == null ? 0 : face.gap());
		if (button.getIcon() != icon) {
			button.setIcon(icon);
			changed = true;
		}
		return changed;
	}

	private static boolean setWidth(@NonNull View view, int width) {
		var params = (LinearLayout.LayoutParams) view.getLayoutParams();
		if (params.width == width && params.weight == 0) {
			return false;
		}
		params.width = width;
		params.weight = 0;
		view.setLayoutParams(params);
		return true;
	}

	private static int outer(@NonNull View view, int width) {
		var params = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
		return width + params.getMarginStart() + params.getMarginEnd();
	}
}
