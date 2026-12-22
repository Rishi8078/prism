package local.prism;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Frosted "liquid glass" panel. Android 11 has no live blur (RenderEffect is Android 12), so it
 * draws a pre-blurred copy of the wallpaper lined up with the screen, then a light tint, a top
 * highlight and a thin bright edge.
 */
final class Glass extends FrameLayout {
    private Bitmap blurred;            // wallpaper (or the top shelf's artwork), blurred (or null)
    private final View screen;         // the view the wallpaper is drawn on
    private final float radius;
    private final Path clip = new Path();
    private final RectF box = new RectF(), dst = new RectF();
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG), tint = new Paint(Paint.ANTI_ALIAS_FLAG),
            shine = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] me = new int[2], bg = new int[2];
    private int lastH;

    Glass(Context c, Bitmap blurred, View screen) {
        super(c);
        this.blurred = blurred; this.screen = screen;
        radius = Home.apl(c, 46);
        setWillNotDraw(false);
        setClipChildren(false); setClipToPadding(false);
        tint.setColor(0x661A1C24);   // APL / tvOS dark glass
        edge.setStyle(Paint.Style.STROKE); edge.setStrokeWidth(Ui.dp(c, 1));
        setElevation(Ui.dp(c, 6));
        setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius); }
        });
    }

    void setBlurred(Bitmap b) { if (b != blurred) { blurred = b; invalidate(); } }

    @Override protected void onDraw(Canvas c) {
        box.set(0, 0, getWidth(), getHeight());
        clip.reset(); clip.addRoundRect(box, radius, radius, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        if (blurred != null) {
            getLocationInWindow(me); screen.getLocationInWindow(bg);
            float x = bg[0] - me[0], y = bg[1] - me[1];
            dst.set(x, y, x + screen.getWidth(), y + screen.getHeight());
            c.drawBitmap(blurred, null, dst, bmp);
        }
        c.drawRect(box, tint);
        if (shine.getShader() == null || lastH != getHeight()) {
            lastH = getHeight();
            float w = getWidth(), h = lastH;
            // light pooling in the top-left corner (an ellipse 120% wide, 90% high), over a faint top-to-bottom wash
            android.graphics.RadialGradient pool = new android.graphics.RadialGradient(0.12f * w, 0, 1.2f * w,
                    new int[]{0x21FFFFFF, 0x08FFFFFF, 0}, new float[]{0, 0.45f, 0.7f}, android.graphics.Shader.TileMode.CLAMP);
            android.graphics.Matrix m = new android.graphics.Matrix(); m.setScale(1, 0.9f * h / (1.2f * w), 0.12f * w, 0); pool.setLocalMatrix(m);
            android.graphics.LinearGradient wash = new android.graphics.LinearGradient(0, 0, 0, h,
                    new int[]{0x12FFFFFF, 0x03FFFFFF, 0x08FFFFFF}, new float[]{0, 0.5f, 1}, android.graphics.Shader.TileMode.CLAMP);
            shine.setShader(new android.graphics.ComposeShader(pool, wash, android.graphics.PorterDuff.Mode.SCREEN));
            // a hairline rim, bright where the light hits (top left) and again at the far corner
            edge.setShader(new android.graphics.LinearGradient(0, 0, w, h, new int[]{0x6BFFFFFF, 0x1AFFFFFF, 0x05FFFFFF, 0x0FFFFFFF, 0x3DFFFFFF},
                    new float[]{0, 0.24f, 0.5f, 0.76f, 1}, android.graphics.Shader.TileMode.CLAMP));
        }
        c.drawRect(box, shine);
        c.restore();
        float h = edge.getStrokeWidth() / 2;
        box.inset(h, h);
        c.drawRoundRect(box, radius, radius, edge);
    }

    /** Cheap strong blur: shrink in halves to about 1/24, then grow back with filtering (twice). */
    static Bitmap blur(Bitmap src) {
        Bitmap b = src;
        int w = src.getWidth(), h = src.getHeight();
        while (w > src.getWidth() / 24) {
            w = Math.max(1, w / 2); h = Math.max(1, h / 2);
            b = Bitmap.createScaledBitmap(b, w, h, true);
        }
        b = Bitmap.createScaledBitmap(b, w * 4, h * 4, true);
        return Bitmap.createScaledBitmap(b, src.getWidth() / 4, src.getHeight() / 4, true);
    }
}
