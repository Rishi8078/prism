package local.prism;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

/**
 * Manual four-corner keystone, worked the way LuminaOS's CorrectionActivity works:
 * one corner is selected at a time (OK moves to the next, clockwise), the arrows move that corner
 * in the direction pressed, holding a key speeds up from 1 to 8 steps, Menu offers reset/undo and
 * Back keeps the result. The full-screen grid shows the projected edges while adjusting.
 *
 * Values (persist.display.keystone_*) are inward offsets in 1/1000 of the screen; like LuminaOS a
 * corner can't pass 0, and a corner plus its opposite neighbour can't exceed 500.
 */
public class KeystoneAct extends Activity {
    static final int LIMIT = 500;
    // corner -> index of its x and y in the 8-value array {ltx,lty,rtx,rty,lbx,lby,rbx,rby}
    static final int LT = 0, RT = 1, LB = 2, RB = 3;
    static final int[] XI = {0, 2, 4, 6}, YI = {1, 3, 5, 7};
    static final int[] OPP_X = {2, 0, 6, 4}, OPP_Y = {5, 7, 1, 3};   // neighbour sharing the same edge
    static final int[] RIGHT_SIGN = {1, -1, 1, -1}, DOWN_SIGN = {1, 1, -1, -1};
    static final int[] NEXT = {RT, RB, LT, LB};                       // clockwise: LT, RT, RB, LB
    static final String[] NAMES = {"Top left", "Top right", "Bottom left", "Bottom right"};

    private int[] v, start;
    private int corner = LT;
    private Grid grid;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        v = ProjectionAct.keystone();
        start = v.clone();
        grid = new Grid(this);
        setContentView(grid);
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        int step = Math.min(8, e.getRepeatCount() + 1);
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: move(-step * RIGHT_SIGN[corner], 0); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: move(step * RIGHT_SIGN[corner], 0); return true;
            case KeyEvent.KEYCODE_DPAD_UP: move(0, -step * DOWN_SIGN[corner]); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: move(0, step * DOWN_SIGN[corner]); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                if (e.getRepeatCount() == 0) { corner = NEXT[corner]; grid.invalidate(); }
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (e.getRepeatCount() == 0) menu();
                return true;
        }
        return super.onKeyDown(code, e);
    }

    private void move(int dx, int dy) {
        int x = XI[corner], y = YI[corner];
        v[x] = clamp(v[x] + dx, v[OPP_X[corner]]);
        v[y] = clamp(v[y] + dy, v[OPP_Y[corner]]);
        ProjectionAct.applyKeystone(v);
        grid.invalidate();
    }

    static int clamp(int value, int opposite) { return Math.max(0, Math.min(LIMIT - opposite, value)); }

    private void menu() {
        Ui.dialog(this).setTitle("Keystone")
                .setItems(new String[]{"Undo changes made here", "Reset all corners", "Cancel"}, (d, w) -> {
                    if (w == 0) v = start.clone();
                    else if (w == 1) v = new int[8];
                    else return;
                    ProjectionAct.applyKeystone(v);
                    grid.invalidate();
                }).show();
    }

    /** Full-screen test grid with the four corner handles and the controls. */
    private final class Grid extends View {
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG),
                fill = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG),
                small = new Paint(Paint.ANTI_ALIAS_FLAG), pill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;

        Grid(Context c) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
            line.setColor(0x33FFFFFF); line.setStrokeWidth(d); line.setStyle(Paint.Style.STROKE);
            edge.setColor(0xFFFFFFFF); edge.setStrokeWidth(3 * d); edge.setStyle(Paint.Style.STROKE);
            text.setColor(0xFFFFFFFF); text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            text.setTextSize(28 * d);
            small.setColor(0xFFC7C6CA); small.setTextAlign(Paint.Align.CENTER); small.setTextSize(15 * d);
            pill.setColor(0xCC1B1B1F);
            setBackgroundColor(0xFF101418);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            for (int i = 1; i < 8; i++) c.drawLine(w * i / 8, 0, w * i / 8, h, line);
            for (int i = 1; i < 6; i++) c.drawLine(0, h * i / 6, w, h * i / 6, line);
            c.drawCircle(w / 2, h / 2, h * 0.36f, line);
            c.drawRect(edge.getStrokeWidth() / 2, edge.getStrokeWidth() / 2, w - edge.getStrokeWidth() / 2, h - edge.getStrokeWidth() / 2, edge);

            float in = 44 * d;
            float[][] pos = {{in, in}, {w - in, in}, {in, h - in}, {w - in, h - in}};
            for (int k = 0; k < 4; k++) {
                boolean sel = k == corner;
                fill.setStyle(Paint.Style.FILL);
                fill.setColor(sel ? Ui.PRIMARY : 0x55FFFFFF);
                c.drawCircle(pos[k][0], pos[k][1], (sel ? 18 : 12) * d, fill);
                if (sel) {
                    fill.setStyle(Paint.Style.STROKE); fill.setStrokeWidth(3 * d); fill.setColor(0xFFFFFFFF);
                    c.drawCircle(pos[k][0], pos[k][1], 26 * d, fill);
                }
            }

            float cy = h / 2;
            c.drawText(NAMES[corner], w / 2, cy - 6 * d, text);
            c.drawText("across " + v[XI[corner]] + "   ·   up/down " + v[YI[corner]], w / 2, cy + 24 * d, small);

            String hint = "Arrows  move corner      OK  next corner      Menu  reset / undo      Back  done";
            float tw = small.measureText(hint) + 48 * d, ph = 40 * d, py = h - 96 * d;
            c.drawRoundRect(new RectF(w / 2 - tw / 2, py, w / 2 + tw / 2, py + ph), ph / 2, ph / 2, pill);
            c.drawText(hint, w / 2, py + ph / 2 - (small.descent() + small.ascent()) / 2, small);
        }
    }
}
