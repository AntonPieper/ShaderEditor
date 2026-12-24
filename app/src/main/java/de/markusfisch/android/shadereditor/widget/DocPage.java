package de.markusfisch.android.shadereditor.widget;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TabStopSpan;
import android.text.style.TypefaceSpan;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.markdown.MarkdownRender;
import de.markusfisch.android.shadereditor.syntax.Style;

// A doc comment laid out to be read, as wide as the view. Prototype.
final class DocPage {
	private static final float SIZE = 1.1f;

	private final Layout layout;
	private final Paint bar = new Paint();
	private final float inset;
	private final int above;

	DocPage(String markdown, int width, CodeAppearance a) {
		TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
		paint.setTextSize(a.paint.getTextSize() * SIZE);
		paint.setColor(a.styleColors[Style.DOC.ordinal()]);
		bar.setColor(a.cardOutlineColor);
		inset = a.charWidth * 1.5f;
		above = a.lineHeight / 4;
		List<MarkdownRender.Block> blocks = MarkdownRender.blocks(markdown,
				null);
		float names = 0;
		for (MarkdownRender.Block block : blocks) {
			int tab = tab(block);
			if (tab > 0) {
				names = Math.max(names, (tab + 2) * a.charWidth);
			}
		}
		names = Math.min(names, width / 3f);
		SpannableStringBuilder sb = new SpannableStringBuilder();
		MarkdownRender.Block last = null;
		for (MarkdownRender.Block block : blocks) {
			// Air before a block of another kind than the one above.
			boolean row = tab(block) > 0;
			if (last != null && (row != tab(last) > 0 ||
					block.kind() != last.kind() || !row &&
					block.kind() == MarkdownRender.Kind.PARAGRAPH)) {
				sb.append('\n');
				sb.setSpan(new RelativeSizeSpan(.35f), sb.length() - 1,
						sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			}
			last = block;
			int start = sb.length();
			List<Object> spans = new ArrayList<>();
			switch (block.kind()) {
				case HEADING -> {
					spans.add(new StyleSpan(Typeface.BOLD));
					spans.add(new RelativeSizeSpan(1.5f - .15f *
							block.level()));
					spans.add(new ForegroundColorSpan(a.textColor));
				}
				case ITEM -> {
					String marker = block.marker().isEmpty() ? "\u2022"
							: block.marker();
					int hang = Math.round(a.charWidth *
							(marker.length() + 1.5f));
					int indent = Math.round(block.level() * 2 * a.charWidth);
					sb.append(marker).append('\t');
					spans.add(new LeadingMarginSpan.Standard(indent,
							indent + hang));
					spans.add(new TabStopSpan.Standard(indent + hang));
				}
				case CODE -> {
					spans.add(new TypefaceSpan("monospace"));
					spans.add(new RelativeSizeSpan(1 / SIZE));
					spans.add(new ForegroundColorSpan(
							a.styleColors[Style.STRING.ordinal()]));
				}
				default -> {
					if (tab(block) > 0) {
						int column = Math.round(names);
						spans.add(new LeadingMarginSpan.Standard(0, column));
						spans.add(new TabStopSpan.Standard(column));
					}
				}
			}
			int text = sb.length();
			sb.append(block.text().text()).append('\n');
			for (MarkdownRender.Mark mark : block.text().marks()) {
				Object[] styles = switch (mark.style()) {
					case EMPHASIS -> new Object[]{new StyleSpan(Typeface.ITALIC)};
					case STRONG -> new Object[]{new StyleSpan(Typeface.BOLD),
							new ForegroundColorSpan(a.textColor)};
					case CODE -> new Object[]{new TypefaceSpan("monospace"),
							new RelativeSizeSpan(1 / SIZE),
							new ForegroundColorSpan(
									a.styleColors[Style.STRING.ordinal()])};
					case LINK -> new Object[]{new ForegroundColorSpan(
							a.styleColors[Style.BUILTIN_FUNCTION.ordinal()])};
					case SITE -> new Object[]{new ForegroundColorSpan(
							a.styleColors[Style.COMMENT.ordinal()])};
				};
				for (Object style : styles) {
					sb.setSpan(style, text + mark.start(), text + mark.end(),
							Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
				}
			}
			for (Object span : spans) {
				sb.setSpan(span, start, sb.length(),
						Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			}
		}
		if (sb.length() > 0) {
			sb.delete(sb.length() - 1, sb.length());
		}
		layout = new StaticLayout(sb, paint,
				Math.max(1, (int) (width - inset)),
				Layout.Alignment.ALIGN_NORMAL, 1.1f, 0, false);
	}

	// Where the name of a row of the table ends; 0 for any other block.
	private static int tab(MarkdownRender.Block block) {
		return block.kind() == MarkdownRender.Kind.PARAGRAPH
				? Math.max(0, block.text().text().indexOf('\t')) : 0;
	}

	int height() {
		return layout.getHeight() + 2 * above;
	}

	void draw(Canvas canvas) {
		canvas.drawRect(0, above, inset / 5, height() - above, bar);
		canvas.translate(inset, above);
		layout.draw(canvas);
		canvas.translate(-inset, -above);
	}

	// Where in source the word is that stands at x and y: as often as the
	// page has it before, source has. The product would keep the offsets.
	int sourceAt(String source, float x, float y) {
		String shown = layout.getText().toString();
		int line = layout.getLineForVertical(Math.round(y) - above);
		int at = layout.getOffsetForHorizontal(line, x - inset);
		int start = at;
		int end = at;
		while (start > 0 && Character.isLetterOrDigit(shown.charAt(start - 1))) {
			--start;
		}
		while (end < shown.length() &&
				Character.isLetterOrDigit(shown.charAt(end))) {
			++end;
		}
		if (start == end) {
			return 0;
		}
		String word = shown.substring(start, end);
		int found = -1;
		for (int i = -1; (i = shown.indexOf(word, i + 1)) > -1 && i <= start; ) {
			int next = source.indexOf(word, found + 1);
			if (next < 0) {
				break;
			}
			found = next;
		}
		return found < 0 ? 0 : found + at - start;
	}
}
