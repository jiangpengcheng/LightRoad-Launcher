package cn.lightroad.home;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;

/** The two cues share one scale. Keep their line breaks until the text or card changes. */
final class CardLyrics {
    private final TextPaint currentPaint = paint(25);
    private final TextPaint followingPaint = paint(19);
    private StaticLayout current, following;
    private String cachedLine, cachedNext;
    private int cachedWidth, cachedHeight;
    private float scale, gap, blockHeight;

    private static TextPaint paint(int size) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTextSize(size);
        return p;
    }

    void clear() {
        cachedLine = cachedNext = null;
        current = following = null;
        cachedWidth = cachedHeight = 0;
    }

    void draw(Canvas canvas, String line, String next, float cx, float top,
              float width, float bottom, int ink, int muted) {
        int w = (int) width, h = (int) (bottom - top);
        if (w <= 0 || h <= 0) return;
        if (TextUtils.isEmpty(line) && TextUtils.isEmpty(next)) {
            clear();
            return;
        }
        if (w != cachedWidth || h != cachedHeight || !TextUtils.equals(line, cachedLine)
                || !TextUtils.equals(next, cachedNext)) {
            cachedWidth = w;
            cachedHeight = h;
            cachedLine = line;
            cachedNext = next;
            fit(normalize(line), normalize(next), w, h);
        }

        currentPaint.setColor(ink);
        followingPaint.setColor(muted);
        int save = canvas.save();
        canvas.translate(cx, (top + bottom - blockHeight * scale) * .5f);
        canvas.scale(scale, scale);
        if (current != null) {
            canvas.translate(-current.getWidth() * .5f, 0);
            current.draw(canvas);
            canvas.translate(current.getWidth() * .5f, current.getHeight() + gap);
        }
        if (following != null) {
            canvas.translate(-following.getWidth() * .5f, 0);
            following.draw(canvas);
        }
        canvas.restoreToCount(save);
    }

    private static String normalize(String text) {
        if (TextUtils.isEmpty(text)) return null;
        if (text.indexOf('\r') >= 0) text = text.replace("\r\n", "\n").replace('\r', '\n');
        return text.replace('\u2028', '\n').replace('\u2029', '\n');
    }

    private static StaticLayout wrap(String text, TextPaint paint, int width) {
        return text == null ? null : new StaticLayout(text, paint, width,
                Layout.Alignment.ALIGN_CENTER, 1f, 0f, true);
    }

    private static int height(StaticLayout layout) {
        return layout == null ? 0 : layout.getHeight();
    }

    private void fit(String line, String next, int w, int h) {
        // Lay out at the original sizes. A wider virtual column lets more words
        // fit per row when the available height requires a smaller type size.
        int width = Math.max(1, w - 2);
        gap = line == null || next == null ? 0 : 12;
        current = wrap(line, currentPaint, width);
        following = wrap(next, followingPaint, width);
        int textHeight = height(current) + height(following);
        if (gap > 0) gap = Math.max(4, Math.min(gap, h - textHeight));
        blockHeight = textHeight + gap;
        scale = Math.min(1, h / blockHeight);
        if (scale < 1) {
            int low = width, high = (int) Math.ceil(width / scale);
            int trial = (int) Math.ceil(width / Math.sqrt(scale));
            for (int i = 0; i < 6 && high - low > 1; i++) {
                StaticLayout a = wrap(line, currentPaint, trial);
                StaticLayout b = wrap(next, followingPaint, trial);
                float total = height(a) + height(b) + gap;
                float byWidth = (float) width / trial, byHeight = h / total;
                if (Math.min(byWidth, byHeight) > scale) {
                    current = a;
                    following = b;
                    blockHeight = total;
                    scale = Math.min(byWidth, byHeight);
                }
                if (byWidth > byHeight) low = trial;
                else high = trial;
                trial = low + (high - low) / 2;
            }
        }
        current = balance(current, line, currentPaint);
        following = balance(following, next, followingPaint);
        // A single wide glyph can exceed the requested width on KitKat.
        float widest = Math.max(widest(current), widest(following));
        if (widest * scale > width) scale = width / widest;
    }

    private static float widest(StaticLayout layout) {
        float max = 0;
        if (layout != null)
            for (int i = 0; i < layout.getLineCount(); i++)
                max = Math.max(max, layout.getLineMax(i));
        return max;
    }

    // Avoid a tiny last row without inserting newlines or increasing the line count.
    private static StaticLayout balance(StaticLayout layout, String text, TextPaint paint) {
        if (layout == null || layout.getLineCount() < 2 || text.indexOf('\n') >= 0) return layout;
        int count = layout.getLineCount();
        float tail = layout.getLineMax(count - 1);
        if (tail >= layout.getWidth() * .65f) return layout;
        float sum = tail;
        for (int i = 0; i < count - 1; i++) sum += layout.getLineMax(i);
        int target = (int) Math.ceil(sum / count);
        for (int i = 0; i < 4 && target < layout.getWidth(); i++) {
            StaticLayout candidate = wrap(text, paint, Math.max(1, target));
            if (candidate.getLineCount() == count && candidate.getHeight() == layout.getHeight()
                    && candidate.getLineMax(count - 1) > tail) return candidate;
            target += (layout.getWidth() - target + 1) / 2;
        }
        return layout;
    }
}
