package id.animasiid.filebebas;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Ikon toggle tampilan file yang digambar vektor sendiri:
 * mode daftar = 3 garis dengan kotak kecil di kiri (seperti gambar
 * referensi saat tampilan grid), mode grid = kotak-kotak kecil
 * (seperti gambar referensi saat tampilan daftar).
 */
final class ViewModeDrawable extends Drawable {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean gridIcon;

    /** gridIcon=true: gambar kotak-kotak; false: gambar garis 3. */
    ViewModeDrawable(int color, boolean gridIcon) {
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
        this.gridIcon = gridIcon;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        float size = Math.min(b.width(), b.height());
        float left = b.exactCenterX() - size / 2f;
        float top = b.exactCenterY() - size / 2f;
        if (gridIcon) {
            // 3x3 kotak membulat
            float cell = size * 0.26f;
            float gap = size * 0.11f;
            float corner = size * 0.05f;
            for (int r = 0; r < 3; r++) {
                for (int c = 0; c < 3; c++) {
                    float x = left + c * (cell + gap);
                    float y = top + r * (cell + gap);
                    canvas.drawRoundRect(new RectF(x, y, x + cell, y + cell),
                            corner, corner, paint);
                }
            }
        } else {
            // 3 baris: kotak kecil di kiri + garis di kanan
            float box = size * 0.20f;
            float lineH = size * 0.13f;
            float corner = size * 0.04f;
            for (int r = 0; r < 3; r++) {
                float y = top + size * 0.06f + r * size * 0.34f;
                canvas.drawRoundRect(new RectF(left, y, left + box, y + box),
                        corner, corner, paint);
                float lineY = y + (box - lineH) / 2f;
                canvas.drawRoundRect(new RectF(left + size * 0.32f, lineY,
                        left + size, lineY + lineH), lineH / 2f, lineH / 2f, paint);
            }
        }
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
        return 72;
    }

    @Override
    public int getIntrinsicHeight() {
        return 72;
    }
}
