package it.mamotools;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;

/**
 * Area di lavoro dell'Immagini Editor. La cornice del ritaglio sta ferma sullo schermo e l'immagine si sposta,
 * si ingrandisce e si ruota "sotto" di lei. Sopra la cornice si puo' disegnare una maschera di appoggio
 * (rettangoli, ellissi, forme libere) che serve solo a centrare l'immagine come si vuole e non finisce nel file.
 */
final class ImageEditView extends View {
    static final int MODE_IMAGE = 0, MODE_RECT = 1, MODE_ELLIPSE = 2, MODE_FREE = 3, MODE_SELECT = 4;
    static final int STYLE_OUTLINE = 0, STYLE_FILL = 1, STYLE_DIM = 2;

    private static final int H_L = 1, H_T = 2, H_R = 4, H_B = 8;

    private final float dens;
    private Bitmap bmp;
    private int bw, bh;

    // trasformazione: il punto (cx,cy) dell'immagine (gia' specchiata) sta al centro della cornice
    private float cx, cy, scale = 1f, angle = 0f;
    private boolean flipH, flipV;

    private final RectF stage = new RectF();
    private final RectF frame = new RectF();
    private float ratio = 0f;          // 0 = libero, altrimenti larghezza/altezza della cornice
    private boolean ratioIsOriginal = true;

    private int mode = MODE_IMAGE;
    private int maskStyle = STYLE_OUTLINE;
    private boolean maskVisible = true;
    private ImageMask mask = new ImageMask();
    private final ArrayList<ArrayList<ImageMask.Shape>> undo = new ArrayList<>();
    private int selected = -1;

    private Runnable onChange;

    private final Paint pImg = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint pDim = new Paint();
    private final Paint pLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix mat = new Matrix();

    // gesti
    private int handle = 0;
    private boolean panning, pinching;
    private float lastX, lastY, pinchDist, pinchMx, pinchMy;
    private ImageMask.Shape drawing;           // forma in corso
    private float startU, startV;
    private int dragCorner = -1;               // angolo in ridimensionamento (0 sx-alto, 1 dx-alto, 2 dx-basso, 3 sx-basso)
    private boolean moved;
    private ValueAnimator anim;

    ImageEditView(Context c) {
        super(c);
        dens = c.getResources().getDisplayMetrics().density;
        pDim.setColor(0xB0000000);
        pLine.setStyle(Paint.Style.STROKE);
        pFill.setStyle(Paint.Style.FILL);
    }

    private float dp(float v) {
        return v * dens;
    }

    void setOnChange(Runnable r) {
        onChange = r;
    }

    private void fire() {
        if (onChange != null) {
            onChange.run();
        }
    }

    // ------------------------------------------------------------------ immagine

    void setBitmap(Bitmap b) {
        bmp = b;
        bw = b.getWidth();
        bh = b.getHeight();
        cx = bw / 2f;
        cy = bh / 2f;
        angle = 0;
        flipH = false;
        flipV = false;
        ratio = bw / (float) bh;
        ratioIsOriginal = true;
        undo.clear();
        mask = new ImageMask();
        selected = -1;
        layoutStage();
        if (stage.width() > 0) {
            frame.set(fitFrame(ratio));
            scale = minScale();
            clampImage();
        }
        invalidate();
        fire();
    }

    boolean hasImage() {
        return bmp != null;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        boolean first = stage.width() <= 0;
        RectF old = new RectF(frame);
        layoutStage();
        if (bmp == null) {
            return;
        }
        if (first || old.width() <= 0) {
            frame.set(fitFrame(ratio > 0 ? ratio : bw / (float) bh));
            scale = minScale();
        } else {
            float asp = old.width() / old.height();
            RectF nf = fitFrame(asp);
            float k = nf.width() / old.width();
            frame.set(nf);
            scale *= k;
        }
        clampImage();
    }

    private void layoutStage() {
        float p = dp(18);
        stage.set(p, p, getWidth() - p, getHeight() - p);
    }

    private RectF fitFrame(float aspect) {
        float sw = stage.width(), sh = stage.height();
        float w, h;
        if (aspect > sw / sh) {
            w = sw;
            h = w / aspect;
        } else {
            h = sh;
            w = h * aspect;
        }
        float cxs = stage.centerX(), cys = stage.centerY();
        return new RectF(cxs - w / 2, cys - h / 2, cxs + w / 2, cys + h / 2);
    }

    private float cos() {
        return (float) Math.cos(Math.toRadians(angle));
    }

    private float sin() {
        return (float) Math.sin(Math.toRadians(angle));
    }

    /** Ingrandimento minimo perche' la cornice resti tutta dentro l'immagine (con la rotazione attuale). */
    private float minScaleFor(RectF f) {
        float c = Math.abs(cos()), s = Math.abs(sin());
        float needW = (f.width() * c + f.height() * s) / bw;
        float needH = (f.width() * s + f.height() * c) / bh;
        return Math.max(needW, needH);
    }

    private float minScale() {
        return minScaleFor(frame);
    }

    private void clampImage() {
        if (bmp == null || frame.width() <= 0) {
            return;
        }
        float ms = minScale();
        if (scale < ms) {
            scale = ms;
        }
        float maxS = Math.max(ms * 14f, 1f);
        if (scale > maxS) {
            scale = maxS;
        }
        float c = Math.abs(cos()), s = Math.abs(sin());
        float hw = (frame.width() * c + frame.height() * s) / (2f * scale);
        float hh = (frame.width() * s + frame.height() * c) / (2f * scale);
        cx = Math.max(hw, Math.min(bw - hw, cx));
        cy = Math.max(hh, Math.min(bh - hh, cy));
    }

    private Matrix imageMatrix() {
        mat.reset();
        if (flipH) {
            mat.postScale(-1, 1, bw / 2f, bh / 2f);
        }
        if (flipV) {
            mat.postScale(1, -1, bw / 2f, bh / 2f);
        }
        mat.postTranslate(-cx, -cy);
        mat.postRotate(angle);
        mat.postScale(scale, scale);
        mat.postTranslate(frame.centerX(), frame.centerY());
        return mat;
    }

    /** Sposta un vettore dello schermo nel suo equivalente sull'immagine (rotazione inversa e scala). */
    private float[] toImageVec(float vx, float vy) {
        float c = cos(), s = sin();
        return new float[]{(vx * c + vy * s) / scale, (-vx * s + vy * c) / scale};
    }

    // ------------------------------------------------------------------ comandi

    void setMode(int m) {
        mode = m;
        drawing = null;
        if (m != MODE_SELECT) {
            selected = -1;
        }
        invalidate();
        fire();
    }

    int getMode() {
        return mode;
    }

    void setMaskVisible(boolean v) {
        maskVisible = v;
        invalidate();
        fire();
    }

    boolean isMaskVisible() {
        return maskVisible;
    }

    void setMaskStyle(int s) {
        maskStyle = s;
        invalidate();
        fire();
    }

    int getMaskStyle() {
        return maskStyle;
    }

    float getAngle() {
        return angle;
    }

    float frameAspect() {
        return frame.height() > 0 ? frame.width() / frame.height() : 1f;
    }

    /** rapporto della cornice scelto: 0 = libero. */
    float getRatio() {
        return ratio;
    }

    boolean isRatioOriginal() {
        return ratioIsOriginal;
    }

    /** Sceglie il rapporto della cornice (0 = libero); original = "come l'immagine". */
    void setRatio(float r, boolean original) {
        if (bmp == null) {
            return;
        }
        ratioIsOriginal = original;
        if (original) {
            r = quarterOdd() ? bh / (float) bw : bw / (float) bh;
        }
        ratio = r;
        if (r > 0) {
            float zoom = scale / Math.max(1e-6f, minScale());
            RectF nf = fitFrame(r);
            animateTo(nf, Math.max(1f, zoom), true);
        } else {
            fire();
        }
    }

    private boolean quarterOdd() {
        int q = Math.round(angle / 90f);
        return Math.abs(q) % 2 == 1;
    }

    void rotate90(int dir) {
        if (bmp == null) {
            return;
        }
        angle += 90f * dir;
        angle = normAngle(angle);
        if (ratio > 0) {
            if (ratioIsOriginal) {
                ratio = quarterOdd() ? bh / (float) bw : bw / (float) bh;
            }
            animateTo(fitFrame(ratio), 1f, false);
        } else {
            float asp = frame.height() / frame.width();
            animateTo(fitFrame(asp), 1f, false);
        }
    }

    void flip(boolean horizontal) {
        if (bmp == null) {
            return;
        }
        // il risultato nella cornice deve apparire specchiato: si specchiano anche l'angolo e il centro
        angle = normAngle(-angle);
        if (horizontal) {
            flipH = !flipH;
            cx = bw - cx;
        } else {
            flipV = !flipV;
            cy = bh - cy;
        }
        clampImage();
        invalidate();
        fire();
    }

    /** Raddrizza: angolo fine (-45..45) in piu' ai quarti di giro. */
    void setFine(float fine) {
        float base = Math.round(angle / 90f) * 90f;
        angle = normAngle(base + fine);
        clampImage();
        invalidate();
        fire();
    }

    float getFine() {
        float base = Math.round(angle / 90f) * 90f;
        return angle - base;
    }

    private static float normAngle(float a) {
        a %= 360f;
        if (a > 180f) {
            a -= 360f;
        }
        if (a <= -180f) {
            a += 360f;
        }
        return a;
    }

    void resetTransform() {
        if (bmp == null) {
            return;
        }
        angle = 0;
        flipH = false;
        flipV = false;
        cx = bw / 2f;
        cy = bh / 2f;
        ratio = bw / (float) bh;
        ratioIsOriginal = true;
        RectF nf = fitFrame(ratio);
        frame.set(nf);
        scale = minScale();
        clampImage();
        invalidate();
        fire();
    }

    private void animateTo(RectF target, float zoom, boolean keepZoom) {
        if (anim != null) {
            anim.cancel();
        }
        final RectF f0 = new RectF(frame);
        final float s0 = scale, cx0 = cx, cy0 = cy;
        // scala di arrivo: ingrandimento minimo per la nuova cornice (per il rapporto nuovo: mantiene lo zoom)
        RectF keep = new RectF(frame);
        frame.set(target);
        float ms = minScale();
        float s1 = keepZoom ? ms * zoom : Math.max(ms, s0 * (target.width() / Math.max(1f, f0.width())));
        float oldCx = cx, oldCy = cy;
        float hwc = cx, hhc = cy;
        // centro di arrivo: stesso punto sotto il centro della cornice, poi vincolato
        scale = s1;
        clampImage();
        final float s1c = scale, cx1 = cx, cy1 = cy;
        frame.set(keep);
        scale = s0;
        cx = oldCx;
        cy = oldCy;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(220);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            frame.set(f0.left + (target.left - f0.left) * t, f0.top + (target.top - f0.top) * t,
                    f0.right + (target.right - f0.right) * t, f0.bottom + (target.bottom - f0.bottom) * t);
            scale = s0 + (s1c - s0) * t;
            cx = cx0 + (cx1 - cx0) * t;
            cy = cy0 + (cy1 - cy0) * t;
            invalidate();
            if (t >= 1f) {
                frame.set(target);
                clampImage();
                fire();
            }
        });
        anim.start();
        fire();
    }

    // ------------------------------------------------------------------ risultato

    /** Dimensioni in pixel del ritaglio alla risoluzione dell'immagine caricata. */
    int[] outputSize() {
        if (bmp == null || scale <= 0) {
            return new int[]{0, 0};
        }
        return new int[]{Math.max(1, Math.round(frame.width() / scale)),
                Math.max(1, Math.round(frame.height() / scale))};
    }

    /** Disegna l'immagine ritagliata (senza maschera). maxSide > 0 la riduce. */
    Bitmap render(int maxSide) {
        int[] sz = outputSize();
        float k = 1f;
        if (maxSide > 0 && Math.max(sz[0], sz[1]) > maxSide) {
            k = maxSide / (float) Math.max(sz[0], sz[1]);
        }
        int ow = Math.max(1, Math.round(sz[0] * k)), oh = Math.max(1, Math.round(sz[1] * k));
        Bitmap out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Matrix m = new Matrix(imageMatrix());
        m.postTranslate(-frame.left, -frame.top);
        float f = ow / frame.width();
        m.postScale(f, f);
        c.drawBitmap(bmp, m, pImg);
        return out;
    }

    // ------------------------------------------------------------------ maschera

    ImageMask getMask() {
        ImageMask m = mask.copy();
        m.aspect = frameAspect();
        return m;
    }

    /** Sostituisce la maschera con una salvata, adattata al rapporto della cornice attuale. */
    void setMask(ImageMask m) {
        pushUndo();
        mask = m.fitTo(frameAspect());
        selected = -1;
        invalidate();
        fire();
    }

    int shapeCount() {
        return mask.shapes.size();
    }

    boolean hasSelection() {
        return selected >= 0 && selected < mask.shapes.size();
    }

    boolean canUndo() {
        return !undo.isEmpty();
    }

    private void pushUndo() {
        ArrayList<ImageMask.Shape> snap = new ArrayList<>();
        for (ImageMask.Shape s : mask.shapes) {
            snap.add(s.copy());
        }
        undo.add(snap);
        if (undo.size() > 40) {
            undo.remove(0);
        }
    }

    void undoMask() {
        if (undo.isEmpty()) {
            return;
        }
        mask.shapes.clear();
        mask.shapes.addAll(undo.remove(undo.size() - 1));
        selected = -1;
        invalidate();
        fire();
    }

    void deleteSelected() {
        if (!hasSelection()) {
            return;
        }
        pushUndo();
        mask.shapes.remove(selected);
        selected = -1;
        invalidate();
        fire();
    }

    void clearMask() {
        if (mask.shapes.isEmpty()) {
            return;
        }
        pushUndo();
        mask.shapes.clear();
        selected = -1;
        invalidate();
        fire();
    }

    // ------------------------------------------------------------------ disegno

    @Override
    protected void onDraw(Canvas c) {
        c.drawColor(0xFF0A0C10);
        if (bmp == null) {
            return;
        }
        c.save();
        c.clipRect(stage);
        c.drawBitmap(bmp, imageMatrix(), pImg);
        c.restore();

        // fuori dalla cornice si scurisce
        c.drawRect(0, 0, getWidth(), frame.top, pDim);
        c.drawRect(0, frame.bottom, getWidth(), getHeight(), pDim);
        c.drawRect(0, frame.top, frame.left, frame.bottom, pDim);
        c.drawRect(frame.right, frame.top, getWidth(), frame.bottom, pDim);

        // griglia dei terzi
        pLine.setPathEffect(null);
        pLine.setStrokeWidth(Math.max(1f, dp(0.7f)));
        pLine.setColor(0x55FFFFFF);
        for (int i = 1; i < 3; i++) {
            float x = frame.left + frame.width() * i / 3f, y = frame.top + frame.height() * i / 3f;
            c.drawLine(x, frame.top, x, frame.bottom, pLine);
            c.drawLine(frame.left, y, frame.right, y, pLine);
        }

        if (maskVisible) {
            drawMask(c);
        }

        // bordo e maniglie
        pLine.setStrokeWidth(dp(1.2f));
        pLine.setColor(0xFFFFFFFF);
        c.drawRect(frame, pLine);
        if (mode == MODE_IMAGE) {
            pLine.setStrokeWidth(dp(3.5f));
            pLine.setColor(Ui.ACCENT);
            float l = dp(20);
            float[][] cs = {{frame.left, frame.top, 1, 1}, {frame.right, frame.top, -1, 1},
                    {frame.right, frame.bottom, -1, -1}, {frame.left, frame.bottom, 1, -1}};
            for (float[] q : cs) {
                c.drawLine(q[0], q[1], q[0] + q[2] * l, q[1], pLine);
                c.drawLine(q[0], q[1], q[0], q[1] + q[3] * l, pLine);
            }
            // centri dei lati
            float m = dp(10);
            c.drawLine(frame.centerX() - m, frame.top, frame.centerX() + m, frame.top, pLine);
            c.drawLine(frame.centerX() - m, frame.bottom, frame.centerX() + m, frame.bottom, pLine);
            c.drawLine(frame.left, frame.centerY() - m, frame.left, frame.centerY() + m, pLine);
            c.drawLine(frame.right, frame.centerY() - m, frame.right, frame.centerY() + m, pLine);
        }
    }

    private float fx(float u) {
        return frame.left + u * frame.width();
    }

    private float fy(float v) {
        return frame.top + v * frame.height();
    }

    private Path shapePath(ImageMask.Shape s) {
        Path p = new Path();
        if (s.type == ImageMask.FREE) {
            for (int i = 0; i + 1 < s.pts.length; i += 2) {
                if (i == 0) {
                    p.moveTo(fx(s.pts[0]), fy(s.pts[1]));
                } else {
                    p.lineTo(fx(s.pts[i]), fy(s.pts[i + 1]));
                }
            }
            p.close();
        } else {
            RectF b = s.bounds();
            RectF r = new RectF(fx(b.left), fy(b.top), fx(b.right), fy(b.bottom));
            if (s.type == ImageMask.ELLIPSE) {
                p.addOval(r, Path.Direction.CW);
            } else {
                p.addRect(r, Path.Direction.CW);
            }
        }
        return p;
    }

    private void drawMask(Canvas c) {
        c.save();
        c.clipRect(frame);
        if (maskStyle == STYLE_DIM && !mask.shapes.isEmpty()) {
            Path all = new Path();
            for (ImageMask.Shape s : mask.shapes) {
                all.addPath(shapePath(s));
            }
            c.save();
            c.clipOutPath(all);
            c.drawRect(frame, pDim);
            c.restore();
        }
        for (int i = 0; i < mask.shapes.size(); i++) {
            drawShape(c, mask.shapes.get(i), i == selected);
        }
        if (drawing != null) {
            drawShape(c, drawing, false);
        }
        c.restore();
        // maniglie della forma selezionata (fuori dal clip per vederle bene)
        if (hasSelection() && mask.shapes.get(selected).type != ImageMask.FREE) {
            RectF b = mask.shapes.get(selected).bounds();
            float[][] q = {{b.left, b.top}, {b.right, b.top}, {b.right, b.bottom}, {b.left, b.bottom}};
            pFill.setColor(0xFFFFFFFF);
            pLine.setPathEffect(null);
            pLine.setStrokeWidth(dp(1.5f));
            pLine.setColor(Ui.ACCENT);
            for (float[] p : q) {
                c.drawCircle(fx(p[0]), fy(p[1]), dp(8), pFill);
                c.drawCircle(fx(p[0]), fy(p[1]), dp(8), pLine);
            }
        }
    }

    private void drawShape(Canvas c, ImageMask.Shape s, boolean sel) {
        Path p = shapePath(s);
        if (maskStyle == STYLE_FILL) {
            pFill.setColor(0x44FFD54F);
            c.drawPath(p, pFill);
        }
        // doppio tratto: scuro sotto e chiaro sopra, per vedersi su qualsiasi immagine
        pLine.setPathEffect(null);
        pLine.setStrokeWidth(dp(4));
        pLine.setColor(0x99000000);
        c.drawPath(p, pLine);
        pLine.setStrokeWidth(dp(2));
        pLine.setColor(sel ? Ui.ACCENT : 0xFFFFD54F);
        if (sel) {
            pLine.setPathEffect(new DashPathEffect(new float[]{dp(8), dp(5)}, 0));
        }
        c.drawPath(p, pLine);
        pLine.setPathEffect(null);
    }

    // ------------------------------------------------------------------ tocco

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bmp == null) {
            return false;
        }
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            getParent().requestDisallowInterceptTouchEvent(true);
            if (anim != null) {
                anim.cancel();
            }
        }
        // due dita: zoom e spostamento dell'immagine, in qualunque modalita'
        if (e.getPointerCount() >= 2) {
            if (a == MotionEvent.ACTION_POINTER_DOWN || !pinching) {
                drawing = null;
                handle = 0;
                panning = false;
                dragCorner = -1;
                pinching = true;
                pinchDist = dist(e);
                pinchMx = (e.getX(0) + e.getX(1)) / 2f;
                pinchMy = (e.getY(0) + e.getY(1)) / 2f;
            } else if (a == MotionEvent.ACTION_MOVE) {
                float d = dist(e);
                float mx = (e.getX(0) + e.getX(1)) / 2f, my = (e.getY(0) + e.getY(1)) / 2f;
                pan(mx - pinchMx, my - pinchMy);
                if (pinchDist > 10f) {
                    zoomAt(d / pinchDist, mx, my);
                }
                pinchDist = d;
                pinchMx = mx;
                pinchMy = my;
                clampImage();
                invalidate();
                fire();
            }
            return true;
        }
        if (pinching) {
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                pinching = false;
            } else if (a == MotionEvent.ACTION_POINTER_UP) {
                // resta un dito: si riparte da li' senza salti
                int keep = e.getActionIndex() == 0 ? 1 : 0;
                lastX = e.getX(keep);
                lastY = e.getY(keep);
                pinching = false;
                panning = mode == MODE_IMAGE;
            }
            return true;
        }
        float x = e.getX(), y = e.getY();
        switch (mode) {
            case MODE_IMAGE:
                return touchImage(a, x, y);
            case MODE_SELECT:
                return touchSelect(a, x, y);
            default:
                return touchDraw(a, x, y);
        }
    }

    private float dist(MotionEvent e) {
        float dx = e.getX(0) - e.getX(1), dy = e.getY(0) - e.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private void pan(float dx, float dy) {
        float[] v = toImageVec(dx, dy);
        cx -= v[0];
        cy -= v[1];
    }

    private void zoomAt(float k, float fx, float fy) {
        float[] before = toImageVec(fx - frame.centerX(), fy - frame.centerY());
        float qx = cx + before[0], qy = cy + before[1];
        float ms = minScale();
        float ns = Math.max(ms, Math.min(Math.max(ms * 14f, 1f), scale * k));
        scale = ns;
        float[] after = toImageVec(fx - frame.centerX(), fy - frame.centerY());
        cx = qx - after[0];
        cy = qy - after[1];
    }

    private int hitHandle(float x, float y) {
        float h = dp(26);
        boolean inX = x > frame.left - h && x < frame.right + h;
        boolean inY = y > frame.top - h && y < frame.bottom + h;
        int f = 0;
        if (Math.abs(x - frame.left) < h && inY) {
            f |= H_L;
        }
        if (Math.abs(x - frame.right) < h && inY) {
            f |= H_R;
        }
        if (Math.abs(y - frame.top) < h && inX) {
            f |= H_T;
        }
        if (Math.abs(y - frame.bottom) < h && inX) {
            f |= H_B;
        }
        // lati opposti vicini (cornice molto piccola): si prende quello piu' vicino
        if ((f & H_L) != 0 && (f & H_R) != 0) {
            f &= Math.abs(x - frame.left) < Math.abs(x - frame.right) ? ~H_R : ~H_L;
        }
        if ((f & H_T) != 0 && (f & H_B) != 0) {
            f &= Math.abs(y - frame.top) < Math.abs(y - frame.bottom) ? ~H_B : ~H_T;
        }
        return f;
    }

    private boolean touchImage(int a, float x, float y) {
        if (a == MotionEvent.ACTION_DOWN) {
            handle = hitHandle(x, y);
            panning = handle == 0;
            lastX = x;
            lastY = y;
        } else if (a == MotionEvent.ACTION_MOVE) {
            if (handle != 0) {
                resizeFrame(x, y);
            } else if (panning) {
                pan(x - lastX, y - lastY);
                lastX = x;
                lastY = y;
                clampImage();
                invalidate();
                fire();
            }
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            if (handle != 0) {
                handle = 0;
                settleFrame();
            }
            panning = false;
        }
        return true;
    }

    /** Trascina un lato o un angolo della cornice: l'immagine resta ferma sullo schermo. */
    private void resizeFrame(float x, float y) {
        float min = dp(64);
        RectF o = new RectF(frame);
        float oldCx = frame.centerX(), oldCy = frame.centerY();
        float l = o.left, t = o.top, r = o.right, b = o.bottom;
        x = Math.max(stage.left, Math.min(stage.right, x));
        y = Math.max(stage.top, Math.min(stage.bottom, y));
        boolean hl = (handle & H_L) != 0, hr = (handle & H_R) != 0, ht = (handle & H_T) != 0,
                hb = (handle & H_B) != 0;
        if (ratio <= 0) {
            if (hl) {
                l = Math.min(x, r - min);
            }
            if (hr) {
                r = Math.max(x, l + min);
            }
            if (ht) {
                t = Math.min(y, b - min);
            }
            if (hb) {
                b = Math.max(y, t + min);
            }
        } else {
            boolean corner = (hl || hr) && (ht || hb);
            float ax = hl ? o.right : o.left, ay = ht ? o.bottom : o.top;   // punto fermo
            if (corner) {
                float w = Math.abs(x - ax), h = Math.abs(y - ay);
                float nw = Math.max(w, h * ratio);
                float availW = hl ? ax - stage.left : stage.right - ax;
                float availH = ht ? ay - stage.top : stage.bottom - ay;
                nw = Math.max(min, Math.min(nw, Math.min(availW, availH * ratio)));
                float nh = nw / ratio;
                l = hl ? ax - nw : ax;
                r = hl ? ax : ax + nw;
                t = ht ? ay - nh : ay;
                b = ht ? ay : ay + nh;
            } else if (hl || hr) {
                float fixed = hl ? o.right : o.left;
                float nw = Math.abs(x - fixed);
                nw = Math.max(min, Math.min(nw, Math.min(hl ? fixed - stage.left : stage.right - fixed,
                        stage.height() * ratio)));
                float nh = nw / ratio;
                float cyy = Math.max(stage.top + nh / 2, Math.min(stage.bottom - nh / 2, oldCy));
                l = hl ? fixed - nw : fixed;
                r = hl ? fixed : fixed + nw;
                t = cyy - nh / 2;
                b = cyy + nh / 2;
            } else {
                float fixed = ht ? o.bottom : o.top;
                float nh = Math.abs(y - fixed);
                nh = Math.max(min / ratio, Math.min(nh, Math.min(ht ? fixed - stage.top : stage.bottom - fixed,
                        stage.width() / ratio)));
                float nw = nh * ratio;
                float cxx = Math.max(stage.left + nw / 2, Math.min(stage.right - nw / 2, oldCx));
                t = ht ? fixed - nh : fixed;
                b = ht ? fixed : fixed + nh;
                l = cxx - nw / 2;
                r = cxx + nw / 2;
            }
        }
        frame.set(l, t, r, b);
        // l'immagine non si muove sullo schermo: il punto al centro della cornice cambia di conseguenza
        float[] v = toImageVec(frame.centerX() - oldCx, frame.centerY() - oldCy);
        cx += v[0];
        cy += v[1];
        invalidate();
        fire();
    }

    /** Dopo il ridimensionamento la cornice si riporta a tutto schermo ingrandendo l'immagine di conseguenza. */
    private void settleFrame() {
        float asp = frame.width() / frame.height();
        RectF nf = fitFrame(asp);
        float k = nf.width() / frame.width();
        final RectF f0 = new RectF(frame);
        final float s0 = scale, cx0 = cx, cy0 = cy;
        RectF keep = new RectF(frame);
        frame.set(nf);
        scale = s0 * k;
        clampImage();
        final float s1 = scale, cx1 = cx, cy1 = cy;
        frame.set(keep);
        scale = s0;
        cx = cx0;
        cy = cy0;
        if (anim != null) {
            anim.cancel();
        }
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(240);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(an -> {
            float t = (float) an.getAnimatedValue();
            frame.set(f0.left + (nf.left - f0.left) * t, f0.top + (nf.top - f0.top) * t,
                    f0.right + (nf.right - f0.right) * t, f0.bottom + (nf.bottom - f0.bottom) * t);
            scale = s0 + (s1 - s0) * t;
            cx = cx0 + (cx1 - cx0) * t;
            cy = cy0 + (cy1 - cy0) * t;
            invalidate();
            if (t >= 1f) {
                frame.set(nf);
                clampImage();
                fire();
            }
        });
        anim.start();
    }

    // ------------------------------------------------------------------ maschera: disegno

    private float toU(float x) {
        return Math.max(0f, Math.min(1f, (x - frame.left) / frame.width()));
    }

    private float toV(float y) {
        return Math.max(0f, Math.min(1f, (y - frame.top) / frame.height()));
    }

    private boolean touchDraw(int a, float x, float y) {
        if (a == MotionEvent.ACTION_DOWN) {
            startU = toU(x);
            startV = toV(y);
            if (mode == MODE_FREE) {
                drawing = new ImageMask.Shape(ImageMask.FREE);
                drawing.pts = new float[]{startU, startV};
            } else {
                drawing = new ImageMask.Shape(mode == MODE_RECT ? ImageMask.RECT : ImageMask.ELLIPSE);
                drawing.l = startU;
                drawing.t = startV;
                drawing.r = startU;
                drawing.b = startV;
            }
        } else if (a == MotionEvent.ACTION_MOVE && drawing != null) {
            float u = toU(x), v = toV(y);
            if (mode == MODE_FREE) {
                int n = drawing.pts.length;
                float dx = (u - drawing.pts[n - 2]) * frame.width(), dy = (v - drawing.pts[n - 1]) * frame.height();
                if (dx * dx + dy * dy > dp(4) * dp(4)) {
                    float[] np = java.util.Arrays.copyOf(drawing.pts, n + 2);
                    np[n] = u;
                    np[n + 1] = v;
                    drawing.pts = np;
                }
            } else {
                drawing.r = u;
                drawing.b = v;
            }
            invalidate();
        } else if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) && drawing != null) {
            boolean ok;
            if (mode == MODE_FREE) {
                ok = drawing.pts.length >= 6;
            } else {
                ok = Math.abs(drawing.r - drawing.l) * frame.width() > dp(10)
                        && Math.abs(drawing.b - drawing.t) * frame.height() > dp(10);
            }
            if (ok && a == MotionEvent.ACTION_UP) {
                pushUndo();
                if (drawing.type != ImageMask.FREE) {
                    RectF b = drawing.bounds();
                    drawing.l = b.left;
                    drawing.t = b.top;
                    drawing.r = b.right;
                    drawing.b = b.bottom;
                }
                mask.shapes.add(drawing);
            }
            drawing = null;
            invalidate();
            fire();
        }
        return true;
    }

    // ------------------------------------------------------------------ maschera: selezione e spostamento

    private boolean inside(ImageMask.Shape s, float u, float v) {
        float tol = dp(14) / Math.max(1f, Math.min(frame.width(), frame.height()));
        if (s.type == ImageMask.FREE) {
            // dentro il poligono, oppure vicino al bordo
            boolean in = false;
            int n = s.pts.length / 2;
            for (int i = 0, j = n - 1; i < n; j = i++) {
                float xi = s.pts[2 * i], yi = s.pts[2 * i + 1], xj = s.pts[2 * j], yj = s.pts[2 * j + 1];
                if ((yi > v) != (yj > v) && u < (xj - xi) * (v - yi) / (yj - yi + 1e-9f) + xi) {
                    in = !in;
                }
            }
            return in;
        }
        RectF b = s.bounds();
        if (s.type == ImageMask.RECT) {
            return u >= b.left - tol && u <= b.right + tol && v >= b.top - tol && v <= b.bottom + tol;
        }
        float rx = Math.max(1e-4f, b.width() / 2f + tol), ry = Math.max(1e-4f, b.height() / 2f + tol);
        float dx = (u - b.centerX()) / rx, dy = (v - b.centerY()) / ry;
        return dx * dx + dy * dy <= 1f;
    }

    private int cornerHit(float x, float y) {
        if (!hasSelection()) {
            return -1;
        }
        ImageMask.Shape s = mask.shapes.get(selected);
        if (s.type == ImageMask.FREE) {
            return -1;
        }
        RectF b = s.bounds();
        float[][] q = {{b.left, b.top}, {b.right, b.top}, {b.right, b.bottom}, {b.left, b.bottom}};
        for (int i = 0; i < 4; i++) {
            float dx = fx(q[i][0]) - x, dy = fy(q[i][1]) - y;
            if (dx * dx + dy * dy < dp(26) * dp(26)) {
                return i;
            }
        }
        return -1;
    }

    private boolean touchSelect(int a, float x, float y) {
        float u = toU(x), v = toV(y);
        if (a == MotionEvent.ACTION_DOWN) {
            moved = false;
            dragCorner = cornerHit(x, y);
            if (dragCorner < 0) {
                int hit = -1;
                for (int i = mask.shapes.size() - 1; i >= 0; i--) {
                    if (inside(mask.shapes.get(i), u, v)) {
                        hit = i;
                        break;
                    }
                }
                selected = hit;
            }
            lastX = x;
            lastY = y;
            invalidate();
            fire();
        } else if (a == MotionEvent.ACTION_MOVE && hasSelection()) {
            if (!moved && Math.abs(x - lastX) + Math.abs(y - lastY) < dp(4)) {
                return true;
            }
            if (!moved) {
                pushUndo();
                moved = true;
            }
            ImageMask.Shape s = mask.shapes.get(selected);
            if (dragCorner >= 0) {
                RectF b = s.bounds();
                float ou = dragCorner == 0 || dragCorner == 3 ? b.right : b.left;
                float ov = dragCorner == 0 || dragCorner == 1 ? b.bottom : b.top;
                s.l = ou;
                s.t = ov;
                s.r = u;
                s.b = v;
            } else {
                RectF bb = s.bounds();
                float du = (x - lastX) / frame.width(), dv = (y - lastY) / frame.height();
                // la forma resta dentro la cornice
                du = Math.max(-bb.left, Math.min(1f - bb.right, du));
                dv = Math.max(-bb.top, Math.min(1f - bb.bottom, dv));
                s.move(du, dv);
            }
            lastX = x;
            lastY = y;
            invalidate();
            fire();
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            if (dragCorner >= 0 && hasSelection()) {
                ImageMask.Shape s = mask.shapes.get(selected);
                RectF b = s.bounds();
                s.l = b.left;
                s.t = b.top;
                s.r = b.right;
                s.b = b.bottom;
            }
            dragCorner = -1;
            invalidate();
            fire();
        }
        return true;
    }
}
