package id.animasiid.filebebas;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Ikon gear sungguhan yang digambar vektor: 8 gigi, badan lingkaran,
 * dan lubang tengah. Tajam di semua kepadatan layar, warna mengikuti tema.
 */
final class GearDrawable extends Drawable {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint holePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    GearDrawable(int color) {
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
        holePaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        float cx = b.exactCenterX();
        float cy = b.exactCenterY();
        float size = Math.min(b.width(), b.height());
        float outer = size * 0.46f;   // ujung gigi
        float body = size * 0.355f;   // badan lingkaran
        float hole = size * 0.165f;   // lubang tengah
        float toothHalf = size * 0.085f;

        int layer = canvas.saveLayer(b.left, b.top, b.right, b.bottom, null);
        // 8 gigi: persegi membulat yang diputar mengelilingi pusat
        RectF tooth = new RectF(cx - toothHalf, cy - outer,
                cx + toothHalf, cy - body * 0.55f);
        float corner = size * 0.035f;
        for (int i = 0; i < 8; i++) {
            canvas.save();
            canvas.rotate(i * 45f, cx, cy);
            canvas.drawRoundRect(tooth, corner, corner, paint);
            canvas.restore();
        }
        // Badan lingkaran
        canvas.drawCircle(cx, cy, body, paint);
        // Lubang tengah (tembus ke latar, apa pun warna latarnya)
        canvas.drawCircle(cx, cy, hole, holePaint);
        canvas.restoreToCount(layer);
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public int getIntrinsicWidth() {
        return 96;
    }

    @Override
    public int getIntrinsicHeight() {
        return 96;
    }
}
