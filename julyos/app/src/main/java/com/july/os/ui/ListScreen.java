package com.july.os.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;

import java.util.ArrayList;
import java.util.List;

/**
 * The design's two list styles in one screen class.
 * BOXED (A2 Home, C1 Music, H1 Settings, A5 Apps, C15): stacked 1px-ink boxes, selected row filled,
 * 16px icon, 14px semibold caps label, right side = value / pill / chevron.
 * LIBRARY (C6 Songs, C14 Queue, B3 schedule, B4 favourites): 44px rows with a hair rule,
 * selected row full-bleed ink; optional lead column ("NOW"), 44px thumbnail, title + sub + value.
 */
public class ListScreen extends Screen {

    public static final int BOXED = 0, LIBRARY = 1;

    public static class Row {
        public int icon;            // Icons.* or 0
        public String label = "";
        public String sub = "";     // library second line
        public String value = "";   // right-side muted text (boxed) / right text (library)
        public String pill;         // outlined pill on the right (boxed), e.g. LIVE
        public boolean pillOn;      // filled pill (D9 "ON")
        public boolean chevron;     // ›
        public String lead;         // library lead column, e.g. NOW / NEXT / 2
        public boolean leadStrong;  // "NOW" row drawn as the current item
        public Bitmap thumb;        // library 44px thumbnail
        public com.july.os.media.Track art; // album cover fetched while the row is on screen
        public boolean thumbSlot;   // reserve the thumbnail square even without art
        public Runnable onSelect;
        public Runnable onLong;

        public Row() {
        }

        public Row(int icon, String label) {
            this.icon = icon;
            this.label = label;
        }

        public Row chevron() { chevron = true; return this; }
        public Row value(String v) { value = v != null ? v : ""; return this; }
        public Row pill(String v) { pill = v; return this; }
        public Row sub(String v) { sub = v != null ? v : ""; return this; }
        public Row lead(String v) { lead = v; return this; }
        public Row on(Runnable r) { onSelect = r; return this; }
        public Row onLong(Runnable r) { onLong = r; return this; }
    }

    protected final List<Row> rows = new ArrayList<Row>();
    protected int style = BOXED;
    protected float rowH = 34f;
    protected int selected = 0;
    protected int top = 0;
    protected String title = "";
    protected String emptyTitle = "Nothing here yet";
    protected String emptySub = "";
    protected boolean showCount = true;
    protected boolean nextStrip = false; // menus (Home, Music, Settings) turn it on
    private final com.july.os.media.Art.Callback artCb = new com.july.os.media.Art.Callback() {
        @Override
        public void onArt() {
            redraw();
        }
    };
    /** Library lists: Prev/Next jump a letter, and the letter shows big while you move fast. */
    protected boolean letterJump = false;
    private long badgeUntil, lastMove;
    private static final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable hideBadge = new Runnable() {
        @Override
        public void run() {
            redraw();
        }
    };
    private float drawnY;  // where the last draw put row `top`, for taps
    private int drawnEnd;

    public ListScreen() {
    }

    public ListScreen(String title, int style, float rowH) {
        this.title = title;
        this.style = style;
        this.rowH = rowH;
    }

    @Override
    public String title() {
        return title;
    }

    @Override
    public String sectionRight() {
        if (!showCount || rows.isEmpty()) return "";
        return (selected + 1) + " / " + rows.size();
    }

    @Override
    public String[][] hints() {
        if (!letterJump) return super.hints();
        return new String[][]{{"Wheel", "Move"}, {"Prev/Next", "Letter"}, {"Center", "Select"}};
    }

    @Override
    public boolean wantsNextStrip() {
        return nextStrip;
    }

    public void setEmpty(String title, String sub) {
        emptyTitle = title;
        emptySub = sub != null ? sub : "";
    }

    public void setRows(List<Row> r) {
        rows.clear();
        rows.addAll(r);
        if (selected >= rows.size()) selected = Math.max(0, rows.size() - 1);
        redraw();
    }

    public Row current() {
        return selected >= 0 && selected < rows.size() ? rows.get(selected) : null;
    }

    /** Space one row takes: boxed rows overlap by their 1px border. */
    private float step() {
        return style == BOXED ? rowH - 1f : rowH;
    }

    private int visible(float t, float b) {
        float avail = (b - Frame.PAD_B) - (t + Frame.PAD_T);
        return Math.max(1, (int) Math.floor((avail + (style == BOXED ? 1f : 0f)) / step()));
    }

    @Override
    public void drawBody(Canvas c, Draw d, float t, float b) {
        if (rows.isEmpty()) {
            // I12: list glyph, then the message.
            float cy = (t + b) / 2f + 10f;
            d.icon(c, Icons.LIST, Draw.W / 2f - 18f, cy - 36f - 12f - 10f, 36f, d.ink, 1.6f);
            d.centered(c, Draw.up(emptyTitle), Draw.W / 2f, cy, d.semi, 14f, d.ink, 0f);
            if (emptySub.length() > 0) {
                d.centered(c, Draw.up(emptySub), Draw.W / 2f, cy + 18f, d.med, 10f, d.muted, Draw.em(10f, 0.06f));
            }
            return;
        }
        int vis = visible(t, b);
        if (selected < top) top = selected;
        if (selected >= top + vis) top = selected - vis + 1;
        top = Math.max(0, Math.min(top, Math.max(0, rows.size() - vis)));
        float y = t + Frame.PAD_T;
        drawnY = y;
        drawnEnd = Math.min(rows.size(), top + vis);
        int end = drawnEnd;
        for (int i = top; i < end; i++) {
            Row r = rows.get(i);
            if (style == BOXED) drawBoxed(c, d, r, y, i == selected);
            else drawLibrary(c, d, r, y, i == selected);
            y += step();
        }
        if (letterJump && android.os.SystemClock.uptimeMillis() < badgeUntil) {
            Row cur = current();
            if (cur != null) {
                float bs = 88f, bx = Draw.W / 2f - bs / 2f, by = (t + b) / 2f - bs / 2f;
                d.fill(c, bx, by, bx + bs, by + bs, d.ink);
                d.centered(c, String.valueOf(letterOf(cur.label)), Draw.W / 2f, by + bs / 2f + 18f, d.semi, 52f, d.bg, 0f);
            }
        }
        // Scroll bar: 3px, just right of the list box (design: right -9px).
        if (rows.size() > vis) {
            float span = vis * step();
            float h = Math.max(18f, span * vis / rows.size());
            float pos = (span - h) * top / Math.max(1, rows.size() - vis);
            float x = Draw.W - Frame.PAD_X + 6f;
            d.fill(c, x, t + Frame.PAD_T + pos, x + 3f, t + Frame.PAD_T + pos + h, d.ink);
        }
    }

    private void drawBoxed(Canvas c, Draw d, Row r, float y, boolean sel) {
        float l = Frame.PAD_X, rr = Draw.W - Frame.PAD_X;
        if (sel) d.fill(c, l, y, rr, y + rowH, d.ink);
        else d.box(c, l, y, rr, y + rowH, d.ink);
        int fg = sel ? d.bg : d.ink;
        float x = l + 14f;
        if (r.icon != 0) {
            d.icon(c, r.icon, x, y + rowH / 2f - 8f, 16f, fg);
            x += 26f;
        }
        float right = rr - 14f;
        float tr = Draw.em(14f, 0.06f);
        // right side first so the label can be fitted to what's left
        float used = 0f;
        if (r.pill != null) {
            used = d.pill(c, r.pill, right, y + rowH / 2f, sel ? d.bg : d.ink, r.pillOn, sel ? d.ink : d.bg);
        } else {
            float vx = right;
            if (r.chevron) {
                boolean small = r.value.length() > 0;
                float cs = small ? 12f : 14f;
                d.icon(c, Icons.CHEVRON, vx - cs, y + rowH / 2f - cs / 2f, cs, r.value.length() > 0 && !sel ? d.muted : fg, 2.2f);
                vx -= cs + (small ? 6f : 0f);
                used = right - vx;
            }
            if (r.value.length() > 0) {
                String v = Draw.up(r.value);
                float vw = d.right(c, d.fit(v, 150f, d.med, 10f, 0.4f), vx, Draw.mid(y, rowH, 10f), d.med, 10f, sel ? d.bg : d.muted, 0.4f);
                used = right - vx + vw + 10f;
            }
        }
        String label = d.fit(Draw.up(r.label), right - used - x - 8f, d.semi, 14f, tr);
        d.text(c, label, x, Draw.mid(y, rowH, 14f), d.semi, 14f, fg, tr);
    }

    private void drawLibrary(Canvas c, Draw d, Row r, float y, boolean sel) {
        boolean now = r.leadStrong;
        boolean filled = sel || now && !hasSelectionElsewhere();
        if (filled) d.fill(c, 0, y, Draw.W, y + rowH, d.ink);
        else d.fill(c, Frame.PAD_X, y + rowH - 1f, Draw.W - Frame.PAD_X, y + rowH, d.hair);
        int fg = filled ? d.bg : d.ink;
        int sub = filled ? Draw.alpha(d.bg, 0.75f) : d.muted;
        float x = Frame.PAD_X;
        if (r.lead != null) {
            d.text(c, r.lead, x, Draw.mid(y, rowH, 10f), d.med, 10f, sub, 0f);
            x += 20f + 12f;
        }
        // Covers are asked for only for rows on screen, so a big library never decodes them all.
        Bitmap thumb = r.thumb != null ? r.thumb
                : r.art != null ? com.july.os.JulyApp.get().art().get(r.art, 44, artCb) : null;
        if (thumb != null || r.thumbSlot) {
            float ts = rowH - 8f;
            if (thumb != null) d.image(c, thumb, x, y + 4f, x + ts, y + 4f + ts);
            else d.fill(c, x, y + 4f, x + ts, y + 4f + ts, filled ? Draw.alpha(d.bg, 0.2f) : d.hair);
            x += ts + 12f;
        }
        float right = Draw.W - Frame.PAD_X;
        if (r.value.length() > 0) {
            right -= d.right(c, r.value, right, Draw.mid(y, rowH, 10f), d.med, 10f, sub, 0f) + 12f;
        }
        float tw = right - x;
        boolean two = r.sub.length() > 0;
        float tBase = two ? y + rowH / 2f - 1f : Draw.mid(y, rowH, 13f);
        d.text(c, d.fit(Draw.up(r.label), tw, filled ? d.semi : d.med, 13f, 0f), x, tBase, filled ? d.semi : d.med, 13f, fg, 0f);
        if (two) {
            float tr = Draw.em(10f, 0.04f);
            d.text(c, d.fit(Draw.up(r.sub), tw, d.med, 10f, tr), x, tBase + 14f, d.med, 10f, sub, tr);
        }
    }

    /** Hook for lists where a NOW row and a separate selection coexist (queue). */
    protected boolean hasSelectionElsewhere() {
        return true;
    }

    @Override
    public boolean onTap(float x, float y) {
        if (y < drawnY) return false;
        int i = top + (int) Math.floor((y - drawnY) / step());
        if (i < top || i >= drawnEnd) return false;
        selected = i;
        return true;
    }

    /** The index letter for a label: A–Z (accents folded), or # for numbers and symbols. */
    public static char letterOf(String label) {
        String l = label == null ? "" : label.trim();
        if (l.length() == 0) return '#';
        char ch = l.charAt(0);
        if (!Character.isLetter(ch)) return '#';
        String base = java.text.Normalizer.normalize(String.valueOf(ch), java.text.Normalizer.Form.NFD);
        ch = Character.toUpperCase(base.charAt(0));
        return ch >= 'A' && ch <= 'Z' ? ch : '#';
    }

    private void showBadge(long ms) {
        badgeUntil = android.os.SystemClock.uptimeMillis() + ms;
        ui.removeCallbacks(hideBadge);
        ui.postDelayed(hideBadge, ms + 30);
    }

    /** Next: first row of the next letter. Prev: start of this letter, or of the one before. */
    private void jumpLetter(boolean forward) {
        if (rows.isEmpty()) return;
        char cur = letterOf(rows.get(selected).label);
        int i = selected;
        if (forward) {
            while (i < rows.size() && letterOf(rows.get(i).label) == cur) i++;
            if (i >= rows.size()) i = rows.size() - 1;
        } else {
            while (i > 0 && letterOf(rows.get(i - 1).label) == cur) i--;
            if (i == selected && i > 0) {
                char prev = letterOf(rows.get(i - 1).label);
                i--;
                while (i > 0 && letterOf(rows.get(i - 1).label) == prev) i--;
            }
        }
        selected = i;
        top = Math.max(0, i); // put the letter's first row at the top of the list
        showBadge(900);
        redraw();
    }

    /** A quick spin of the wheel shows the letter you're passing through. */
    private void moved() {
        if (!letterJump) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastMove < 120) showBadge(600);
        lastMove = now;
    }

    @Override
    public boolean onKey(Key k) {
        switch (k) {
            case UP:
                if (selected > 0) { selected--; moved(); redraw(); }
                return true;
            case DOWN:
                if (selected < rows.size() - 1) { selected++; moved(); redraw(); }
                return true;
            case NEXT:
            case PREV:
                if (!letterJump || rows.isEmpty()) return false;
                jumpLetter(k == Key.NEXT);
                return true;
            case CENTER: {
                Row r = current();
                if (r != null && r.onSelect != null) r.onSelect.run();
                return true;
            }
            case CENTER_LONG: {
                Row r = current();
                if (r != null && r.onLong != null) { r.onLong.run(); return true; }
                return false;
            }
            default:
                return false;
        }
    }
}
