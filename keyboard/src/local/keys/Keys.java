package local.keys;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.inputmethodservice.InputMethodService;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Prism Keys: an on-screen keyboard driven by the remote. Arrows move the highlight, OK types the key,
 * Back closes. Layout, key shapes and word list come from Opensolr Keys (MIT, see LICENSE-opensolr-keys.txt);
 * touch typing, autocorrect, emoji and Romanian were left out, D-pad navigation and the Prism look added.
 */
public class Keys extends InputMethodService {
    private Board board;

    @Override public void onCreate() { super.onCreate(); Words.load(this); }
    @Override public View onCreateInputView() {
        getWindow().getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));   // only the card is drawn
        board = new Board(this); return board;
    }
    @Override public boolean onEvaluateFullscreenMode() { return false; }   // no full-screen text box in landscape
    // The BT remote registers as a hardware keyboard, which would otherwise keep the on-screen keyboard hidden.
    @Override public boolean onEvaluateInputViewShown() { super.onEvaluateInputViewShown(); return true; }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        board.start(info);
    }

    @Override public void onUpdateSelection(int os, int oe, int ns, int ne, int cs, int ce) {
        super.onUpdateSelection(os, oe, ns, ne, cs, ce);
        if (board != null) board.refresh();
    }

    private boolean ours(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                return board != null && isInputViewShown();
            default: return false;
        }
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (!ours(code)) return super.onKeyDown(code, e);
        board.key(code, e.getRepeatCount());
        return true;
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) { return ours(code) || super.onKeyUp(code, e); }

    // ---------------------------------------------------------------------------------------------

    static final int CHAR = 0, SHIFT = 1, DELETE = 2, MODE = 3, SPACE = 4, ENTER = 5, WORD = 6;
    static final int LETTERS = 0, NUMBERS = 1, SYMBOLS = 2;
    static final int OFF = 0, ONCE = 1, LOCK = 2;

    static final class Key {
        final int type; final String text; final float weight;
        final RectF r = new RectF();
        Key(int type, String text, float weight) { this.type = type; this.text = text; this.weight = weight; }
    }

    static List<Key> chars(String s) {
        List<Key> l = new ArrayList<>();
        for (char ch : s.toCharArray()) l.add(new Key(CHAR, String.valueOf(ch), 1));
        return l;
    }

    static List<Key> row(List<Key> mid, Key first, Key last) {
        List<Key> l = new ArrayList<>(); l.add(first); l.addAll(mid); l.add(last); return l;
    }

    static List<Key> bottom(String mode) {
        return Arrays.asList(new Key(MODE, mode, 1.5f), new Key(SPACE, "space", 5.5f), new Key(CHAR, ".", 1), new Key(ENTER, "", 2));
    }

    /** Opensolr Keys' pages: the number row on every page, so the keyboard keeps its size. */
    static List<List<Key>> rows(int mode) {
        switch (mode) {
            case NUMBERS: return Arrays.asList(chars("1234567890"), chars("-/:;()$&@\""), chars("#%*+=_~<>"),
                    row(chars(".,?!'^`"), new Key(MODE, "#+=", 1.5f), new Key(DELETE, "", 1.5f)), bottom("ABC"));
            case SYMBOLS: return Arrays.asList(chars("[]{}#%^*+="), chars("_\\|~<>€£¥•"), chars("°§¶©®™±×÷"),
                    row(chars(",?!'„”…"), new Key(MODE, "123", 1.5f), new Key(DELETE, "", 1.5f)), bottom("ABC"));
            default: return Arrays.asList(chars("1234567890"), chars("qwertyuiop"), chars("asdfghjkl"),
                    row(chars("zxcvbnm"), new Key(SHIFT, "", 1.5f), new Key(DELETE, "", 1.5f)), bottom("123"));
        }
    }

    final class Board extends View {
        // sizes in px for the 1080p panel, scaled to the real screen width
        private final float u = getResources().getDisplayMetrics().widthPixels / 1920f;
        private final float keyH = 52 * u, gap = 9 * u, barH = 44 * u, padTop = 16 * u, padBottom = 18 * u, margin = 26 * u,
                side = 22 * u, radius = 12 * u, cardRadius = 34 * u;
        private final float width = Math.min(getResources().getDisplayMetrics().widthPixels * 0.6f, 1150 * u);   // the keys; the card adds `side`
        private final RectF card = new RectF();

        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG),
                text = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF tmp = new RectF();

        private EditorInfo info = new EditorInfo();
        private List<List<Key>> rows = rows(LETTERS);
        private final List<Key> bar = new ArrayList<>();   // word suggestions, row -1
        private int mode = LETTERS, shift = OFF, row = 1, col = 0;
        private Key focus, was;
        private float t = 1;   // focus animation, 0 to 1
        private final ValueAnimator anim = ValueAnimator.ofFloat(0, 1).setDuration(140);
        private String typed = "";
        private boolean suggest;

        Board(Context c) {
            super(c);
            stroke.setStyle(Paint.Style.STROKE); stroke.setStrokeCap(Paint.Cap.ROUND); stroke.setStrokeJoin(Paint.Join.ROUND);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            glow.setShadowLayer(22 * u, 0, 6 * u, 0x99000000);
            anim.setInterpolator(new DecelerateInterpolator(1.6f));
            anim.addUpdateListener(a -> { t = (float) a.getAnimatedValue(); invalidate(); });
        }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), (int) (padTop + barH + gap + 5 * keyH + 4 * gap + padBottom + margin));
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { layout(); }

        void start(EditorInfo e) {
            info = e;
            int cls = e.inputType & InputType.TYPE_MASK_CLASS, var = e.inputType & InputType.TYPE_MASK_VARIATION;
            boolean numeric = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME;
            suggest = cls == InputType.TYPE_CLASS_TEXT && var != InputType.TYPE_TEXT_VARIATION_PASSWORD
                    && var != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD && var != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                    && var != InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS && var != InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
                    && var != InputType.TYPE_TEXT_VARIATION_URI;
            shift = OFF;
            setMode(numeric ? NUMBERS : LETTERS);
            row = numeric ? 0 : 1; col = 0;
            focus = rows.get(row).get(col); was = null; t = 1;
            refresh();
        }

        private void setMode(int m) { mode = m; rows = rows(m); layout(); }

        /** After any change to the text: suggestions for the word being typed, and the automatic capital. */
        void refresh() {
            InputConnection ic = getCurrentInputConnection();
            typed = "";
            if (ic != null && suggest) {
                CharSequence before = ic.getTextBeforeCursor(40, 0);
                if (before != null) {
                    int i = before.length();
                    while (i > 0 && (Character.isLetter(before.charAt(i - 1)) || before.charAt(i - 1) == '\'')) i--;
                    typed = before.subSequence(i, before.length()).toString();
                }
            }
            bar.clear();
            if (!typed.isEmpty()) for (String w : Words.complete(typed, 5)) bar.add(new Key(WORD, w, 1));
            if (mode == LETTERS && shift != LOCK && ic != null)
                shift = (info.inputType & (InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)) != 0
                        && ic.getCursorCapsMode(info.inputType) != 0 ? ONCE : (shift == ONCE && typed.isEmpty() ? shift : OFF);
            if (row == -1 && bar.isEmpty()) { row = 1; focus = nearest(rows.get(row), focus); }
            if (row == -1) { col = Math.min(col, bar.size() - 1); focus = bar.get(col); }
            layout();
        }

        private void layout() {
            if (getWidth() == 0) return;
            float x0 = (getWidth() - width) / 2;
            card.set(x0 - side, 0, x0 + width + side, getHeight() - margin);
            fill.setShader(null);
            float unit = (width - 9 * gap) / 10, y = padTop + barH + gap;
            for (List<Key> r : rows) {
                float sum = 0; for (Key k : r) sum += k.weight;
                float x = (getWidth() - (sum * unit + (sum - 1) * gap)) / 2;   // keys keep the 10-key width; short rows are centred
                for (Key k : r) {
                    float w = k.weight * unit + (k.weight - 1) * gap;
                    k.r.set(x, y, x + w, y + keyH); x += w + gap;
                }
                y += keyH + gap;
            }
            text.setTextSize(keyH * 0.42f);
            float[] ws = new float[bar.size()]; float total = 0, pad = 34 * u;
            for (int i = 0; i < ws.length; i++) { ws[i] = Math.max(text.measureText(bar.get(i).text) + 2 * pad, 150 * u); total += ws[i] + gap; }
            float x = Math.max(x0, (getWidth() - total + gap) / 2);
            for (int i = 0; i < ws.length; i++) { bar.get(i).r.set(x, padTop, x + ws[i], padTop + barH); x += ws[i] + gap; }
            invalidate();
        }

        // --- remote ---------------------------------------------------------------------------

        void key(int code, int repeat) {
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT: if (repeat % 2 == 0) move(0, -1); break;
                case KeyEvent.KEYCODE_DPAD_RIGHT: if (repeat % 2 == 0) move(0, 1); break;
                case KeyEvent.KEYCODE_DPAD_UP: if (repeat % 2 == 0) move(-1, 0); break;
                case KeyEvent.KEYCODE_DPAD_DOWN: if (repeat % 2 == 0) move(1, 0); break;
                default:   // OK: type the key; held, only delete and space repeat
                    if (repeat == 0 || ((focus.type == DELETE || focus.type == SPACE) && repeat % 2 == 0)) press(focus);
            }
        }

        private List<Key> line(int r) { return r == -1 ? bar : rows.get(r); }

        private void move(int dr, int dc) {
            Key to;
            if (dc != 0) {
                List<Key> l = line(row);
                col = (l.indexOf(focus) + dc + l.size()) % l.size();   // wraps round the row
                to = l.get(col);
            } else {
                int r = row + dr;
                if (r < (bar.isEmpty() ? 0 : -1) || r >= rows.size()) return;
                to = nearest(line(r), focus); row = r; col = line(r).indexOf(to);
            }
            setFocus(to);
        }

        private Key nearest(List<Key> l, Key from) {
            Key best = l.get(0);
            for (Key k : l) if (Math.abs(k.r.centerX() - from.r.centerX()) < Math.abs(best.r.centerX() - from.r.centerX())) best = k;
            return best;
        }

        private void setFocus(Key k) {
            if (k == focus) return;
            was = focus; focus = k; anim.cancel(); t = 0; anim.start();
        }

        private void press(Key k) {
            InputConnection ic = getCurrentInputConnection();
            if (ic == null) return;
            switch (k.type) {
                case CHAR:
                    ic.commitText(mode == LETTERS && shift != OFF ? k.text.toUpperCase() : k.text, 1);
                    if (shift == ONCE) shift = OFF;
                    break;
                case SPACE: ic.commitText(" ", 1); break;
                case DELETE:
                    CharSequence sel = ic.getSelectedText(0);
                    if (sel != null && sel.length() > 0) ic.commitText("", 1); else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
                    break;
                case SHIFT: shift = (shift + 1) % 3; invalidate(); return;
                case MODE:
                    int m = k.text.equals("ABC") ? LETTERS : k.text.equals("#+=") ? SYMBOLS : NUMBERS;
                    setMode(m);
                    if (row >= 0) { col = Math.min(col, rows.get(row).size() - 1); focus = nearest(rows.get(row), focus); }
                    refresh();
                    return;
                case ENTER: enter(ic); break;
                case WORD:
                    ic.beginBatchEdit();
                    ic.deleteSurroundingText(typed.length(), 0);
                    ic.commitText(recase(typed, k.text) + " ", 1);
                    ic.endBatchEdit();
                    row = 1; setFocus(nearest(rows.get(1), focus)); col = rows.get(1).indexOf(focus);
                    break;
            }
            refresh();
        }

        private int action() {
            return (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0 ? EditorInfo.IME_ACTION_NONE
                    : info.imeOptions & EditorInfo.IME_MASK_ACTION;
        }

        private void enter(InputConnection ic) {
            int a = action();
            if (a == EditorInfo.IME_ACTION_NONE || a == EditorInfo.IME_ACTION_UNSPECIFIED) {
                if ((info.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0) ic.commitText("\n", 1);
                else sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
            } else ic.performEditorAction(a);
        }

        private String enterLabel() {
            switch (action()) {
                case EditorInfo.IME_ACTION_SEARCH: return "search";
                case EditorInfo.IME_ACTION_GO: return "go";
                case EditorInfo.IME_ACTION_SEND: return "send";
                case EditorInfo.IME_ACTION_NEXT: return "next";
                case EditorInfo.IME_ACTION_DONE: return "done";
                default: return null;   // the return arrow
            }
        }

        // --- drawing ----------------------------------------------------------------------------

        @Override protected void onDraw(Canvas c) {
            fill.setColor(0xFF161618);   // solid black card (the user tried glass and preferred this)
            c.drawRoundRect(card, cardRadius, cardRadius, fill);
            for (Key k : bar) if (k != focus && k != was) drawKey(c, k, 0);
            for (List<Key> r : rows) for (Key k : r) if (k != focus && k != was) drawKey(c, k, 0);
            if (was != null && (bar.contains(was) || inRows(was))) drawKey(c, was, 1 - t);
            drawKey(c, focus, t);
        }

        private boolean inRows(Key k) { for (List<Key> r : rows) if (r.contains(k)) return true; return false; }

        private int mix(int a, int b, float f) {
            int r = 0;
            for (int s = 0; s < 32; s += 8) {
                int x = (a >>> s) & 0xff, y = (b >>> s) & 0xff;
                r |= ((int) (x + (y - x) * f) & 0xff) << s;
            }
            return r;
        }

        /** f: how focused (0 to 1); a focused key grows, turns white and casts a shadow, like Prism's tiles. */
        private void drawKey(Canvas c, Key k, float f) {
            if (k == null) return;
            boolean special = k.type != CHAR && k.type != SPACE && k.type != WORD;
            int base = k.type == WORD ? 0x00FFFFFF : k.type == ENTER ? 0xFF56565A : special ? 0xFF2C2C2E : 0xFF3A3A3C;
            if (k.type == SHIFT && shift != OFF) base = 0xFFD1D1D6;
            int ink = k.type == SHIFT && shift != OFF ? 0xFF1C1C1E : k.type == WORD ? 0xE6FFFFFF : 0xFFFFFFFF;
            int bg = mix(base, 0xFFF5F5F7, f), fg = mix(ink, 0xFF1C1C1E, f);
            float s = 1 + 0.12f * f * (k.type == SPACE ? 0.3f : k.type == WORD ? 0.6f : 1);   // wide keys grow less
            c.save();
            c.scale(s, s, k.r.centerX(), k.r.centerY());
            float rad = k.type == WORD ? k.r.height() / 2 : radius;
            if (f > 0.01f) { glow.setColor(bg); glow.setAlpha((int) (255 * Math.min(1, f * 1.5f))); c.drawRoundRect(k.r, rad, rad, glow); }
            fill.setColor(bg);
            if (Color.alpha(bg) > 0) c.drawRoundRect(k.r, rad, rad, fill);
            float cx = k.r.centerX(), cy = k.r.centerY();
            text.setColor(fg);
            switch (k.type) {
                case CHAR:
                    text.setTextSize(keyH * 0.46f);
                    label(c, mode == LETTERS && shift != OFF ? k.text.toUpperCase() : k.text, cx, cy);
                    break;
                case WORD: text.setTextSize(keyH * 0.42f); label(c, recase(typed, k.text), cx, cy); break;
                case SHIFT: drawShift(c, cx, cy, fg); break;
                case DELETE: drawDelete(c, cx, cy, fg); break;
                case ENTER:
                    String l = enterLabel();
                    if (l == null) drawReturn(c, cx, cy, fg); else { text.setTextSize(keyH * 0.34f); label(c, l, cx, cy); }
                    break;
                default: text.setTextSize(keyH * 0.34f); label(c, k.text, cx, cy);
            }
            c.restore();
        }

        private void label(Canvas c, String s, float cx, float cy) { c.drawText(s, cx, cy - (text.descent() + text.ascent()) / 2, text); }

        // Shift, delete and return glyphs drawn as in Opensolr Keys' KeyboardView
        private void drawShift(Canvas c, float cx, float cy, int ink) {
            float s = keyH * 0.2f, dy = shift == LOCK ? -s * 0.15f : 0;
            path.reset();
            path.moveTo(cx, cy - s + dy); path.lineTo(cx + s, cy + dy); path.lineTo(cx + s * 0.5f, cy + dy);
            path.lineTo(cx + s * 0.5f, cy + s * 0.85f + dy); path.lineTo(cx - s * 0.5f, cy + s * 0.85f + dy);
            path.lineTo(cx - s * 0.5f, cy + dy); path.lineTo(cx - s, cy + dy); path.close();
            stroke.setColor(ink); stroke.setStrokeWidth(2.6f * u);
            if (shift == OFF) { c.drawPath(path, stroke); return; }
            fill.setColor(ink); c.drawPath(path, fill);
            if (shift == LOCK) c.drawLine(cx - s * 0.5f, cy + s * 1.25f, cx + s * 0.5f, cy + s * 1.25f, stroke);
        }

        private void drawDelete(Canvas c, float cx, float cy, int ink) {
            float s = keyH * 0.19f;
            path.reset();
            path.moveTo(cx - s * 1.25f, cy); path.lineTo(cx - s * 0.5f, cy - s * 0.8f); path.lineTo(cx + s * 1.15f, cy - s * 0.8f);
            path.lineTo(cx + s * 1.15f, cy + s * 0.8f); path.lineTo(cx - s * 0.5f, cy + s * 0.8f); path.close();
            stroke.setColor(ink); stroke.setStrokeWidth(2.6f * u);
            c.drawPath(path, stroke);
            float ox = cx + s * 0.3f, r = s * 0.33f;
            c.drawLine(ox - r, cy - r, ox + r, cy + r, stroke);
            c.drawLine(ox - r, cy + r, ox + r, cy - r, stroke);
        }

        private void drawReturn(Canvas c, float cx, float cy, int ink) {
            float s = keyH * 0.18f;
            stroke.setColor(ink); stroke.setStrokeWidth(3f * u);
            path.reset();
            path.moveTo(cx + s, cy - s * 0.9f); path.lineTo(cx + s, cy + s * 0.2f); path.lineTo(cx - s, cy + s * 0.2f);
            c.drawPath(path, stroke);
            path.reset();
            path.moveTo(cx - s * 0.3f, cy - s * 0.5f); path.lineTo(cx - s, cy + s * 0.2f); path.lineTo(cx - s * 0.3f, cy + s * 0.9f);
            c.drawPath(path, stroke);
        }
    }

    /** A suggestion in the case it was typed in: Net → Netflix, NET → NETFLIX; I is always a capital. */
    static String recase(String typed, String w) {
        if (w.equals("i") || w.startsWith("i'")) w = "I" + w.substring(1);
        if (typed.isEmpty()) return w;
        if (typed.length() > 1 && typed.equals(typed.toUpperCase())) return w.toUpperCase();
        if (Character.isUpperCase(typed.charAt(0))) return Character.toUpperCase(w.charAt(0)) + w.substring(1);
        return w;
    }

    /** The commonest English words (from Opensolr Keys' dict_en.bin), sorted, with how often each is used. */
    static final class Words {
        private static volatile String[] words = new String[0];
        private static volatile int[] freq = new int[0];

        static void load(Context c) {
            if (words.length > 0) return;
            Context app = c.getApplicationContext();
            new Thread(() -> {
                List<String> w = new ArrayList<>(30000); List<Integer> f = new ArrayList<>(30000);
                try (BufferedReader r = new BufferedReader(new InputStreamReader(app.getAssets().open("words.txt"), "UTF-8"))) {
                    for (String l; (l = r.readLine()) != null; ) {
                        int tab = l.indexOf('\t');
                        w.add(l.substring(0, tab)); f.add(Integer.parseInt(l.substring(tab + 1)));
                    }
                } catch (Exception e) { android.util.Log.w("Keys", "words: " + e); return; }
                int[] fr = new int[f.size()]; for (int i = 0; i < fr.length; i++) fr[i] = f.get(i);
                freq = fr; words = w.toArray(new String[0]);
            }).start();
        }

        /** The n commonest words that start with what was typed (and are longer than it). */
        static List<String> complete(String typed, int n) {
            String[] w = words; int[] f = freq;
            String p = typed.toLowerCase();
            int i = Arrays.binarySearch(w, p); if (i < 0) i = -i - 1;
            List<Integer> top = new ArrayList<>();
            for (; i < w.length && w[i].startsWith(p); i++) {
                if (w[i].length() == p.length()) continue;
                int at = top.size();
                while (at > 0 && f[top.get(at - 1)] < f[i]) at--;
                if (at < n) { top.add(at, i); if (top.size() > n) top.remove(n); }
            }
            List<String> out = new ArrayList<>();
            for (int k : top) out.add(w[k]);
            return out;
        }
    }
}
