package id.animasiid.filebebas;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Ikon aksi mode pilih yang digambar vektor sendiri (tanpa tulisan):
 * salin, potong, bagikan, hapus, lainnya, dan batal/tutup.
 */
final class SelectionIconDrawable extends Drawable {

    static final int COPY = 0;
    static final int CUT = 1;
    static final int SHARE = 2;
    static final int DELETE = 3;
    static final int MORE = 4;
    static final int CLOSE = 5;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int kind;

    SelectionIconDrawable(int color, int kind) {
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        this.kind = kind;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        float size = Math.min(b.width(), b.height());
        float x = b.exactCenterX() - size / 2f;
        float y = b.exactCenterY() - size / 2f;
        paint.setStrokeWidth(Math.max(2f, size * 0.075f));
        switch (kind) {
            case COPY: {
                // Dua lembar bertumpuk
                canvas.drawRoundRect(new RectF(x + size * 0.30f, y + size * 0.08f,
                        x + size * 0.90f, y + size * 0.68f),
                        size * 0.08f, size * 0.08f, paint);
                canvas.drawRoundRect(new RectF(x + size * 0.10f, y + size * 0.28f,
                        x + size * 0.70f, y + size * 0.92f),
                        size * 0.08f, size * 0.08f, paint);
                break;
            }
            case CUT: {
                // Gunting: dua lingkaran pegangan + dua mata menyilang
                canvas.drawCircle(x + size * 0.26f, y + size * 0.76f, size * 0.16f, paint);
                canvas.drawCircle(x + size * 0.26f, y + size * 0.24f, size * 0.16f, paint);
                canvas.drawLine(x + size * 0.38f, y + size * 0.66f,
                        x + size * 0.88f, y + size * 0.12f, paint);
                canvas.drawLine(x + size * 0.38f, y + size * 0.34f,
                        x + size * 0.88f, y + size * 0.88f, paint);
                break;
            }
            case SHARE: {
                // Tiga titik terhubung (ikon bagikan Android)
                float r = size * 0.13f;
                float ax = x + size * 0.24f, ay = y + size * 0.50f;
                float bx = x + size * 0.76f, by = y + size * 0.18f;
                float cx = x + size * 0.76f, cy = y + size * 0.82f;
                canvas.drawLine(ax, ay, bx, by, paint);
                canvas.drawLine(ax, ay, cx, cy, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(ax, ay, r, paint);
                canvas.drawCircle(bx, by, r, paint);
                canvas.drawCircle(cx, cy, r, paint);
                paint.setStyle(Paint.Style.STROKE);
                break;
            }
            case DELETE: {
                // Tempat sampah: tutup, pegangan, badan, garis dalam
                canvas.drawLine(x + size * 0.12f, y + size * 0.22f,
                        x + size * 0.88f, y + size * 0.22f, paint);
                canvas.drawLine(x + size * 0.38f, y + size * 0.22f,
                        x + size * 0.42f, y + size * 0.10f, paint);
                canvas.drawLine(x + size * 0.42f, y + size * 0.10f,
                        x + size * 0.58f, y + size * 0.10f, paint);
                canvas.drawLine(x + size * 0.58f, y + size * 0.10f,
                        x + size * 0.62f, y + size * 0.22f, paint);
                canvas.drawLine(x + size * 0.20f, y + size * 0.22f,
                        x + size * 0.26f, y + size * 0.90f, paint);
                canvas.drawLine(x + size * 0.26f, y + size * 0.90f,
                        x + size * 0.74f, y + size * 0.90f, paint);
                canvas.drawLine(x + size * 0.74f, y + size * 0.90f,
                        x + size * 0.80f, y + size * 0.22f, paint);
                canvas.drawLine(x + size * 0.42f, y + size * 0.40f,
                        x + size * 0.44f, y + size * 0.74f, paint);
                canvas.drawLine(x + size * 0.58f, y + size * 0.40f,
                        x + size * 0.56f, y + size * 0.74f, paint);
                break;
            }
            case MORE: {
                paint.setStyle(Paint.Style.FILL);
                float r = size * 0.09f;
                canvas.drawCircle(x + size * 0.50f, y + size * 0.18f, r, paint);
                canvas.drawCircle(x + size * 0.50f, y + size * 0.50f, r, paint);
                canvas.drawCircle(x + size * 0.50f, y + size * 0.82f, r, paint);
                paint.setStyle(Paint.Style.STROKE);
                break;
            }
            default: { // CLOSE
                canvas.drawLine(x + size * 0.20f, y + size * 0.20f,
                        x + size * 0.80f, y + size * 0.80f, paint);
                canvas.drawLine(x + size * 0.80f, y + size * 0.20f,
                        x + size * 0.20f, y + size * 0.80f, paint);
                break;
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
