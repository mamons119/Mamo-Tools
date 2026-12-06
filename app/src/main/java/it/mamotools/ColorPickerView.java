package it.mamotools;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.ComposeShader;
import android.graphics.PorterDuff;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.util.Locale;

/**
 * Selettore di colore "classico": quadrato saturazione/luminosita', barra della tinta e codice esadecimale.
 */
final class ColorPickerView extends LinearLayout {
    interface Listener {
        void onColor(int color);
    }

    private final float[] hsv = {0f, 1f, 1f};
    private final Listener listener;
    private final SvView sv;
    private final HueView hue;
    private final View swatch;
    private final EditText hex;
    private boolean updatingHex;

    ColorPickerView(Context c, int color, Listener l) {
        super(c);
        listener = l;
        setOrientation(VERTICAL);
        Color.colorToHSV(color, hsv);
        sv = new SvView(c);
        addView(sv, new LayoutParams(Ui.MATCH, Ui.dp(c, 180)));
        hue = new HueView(c);
        addView(hue, Ui.lp(c, Ui.MATCH, Ui.dp(c, 30), 0, 12));

        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        swatch = new View(c);
        row.addView(swatch, new LayoutParams(Ui.dp(c, 44), Ui.dp(c, 44)));
        hex = new EditText(c);
        hex.setSingleLine(true);
        hex.setTextColor(Ui.TEXT);
        hex.setHintTextColor(Ui.DIM);
        hex.setHint("#RRGGBB");
        hex.setTextSize(15);
        hex.setTypeface(android.graphics.Typeface.MONOSPACE);
        hex.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7), new InputFilter.AllCaps()});
        hex.setBackground(Ui.round(c, Ui.CARD2, 12));
        hex.setPadding(Ui.dp(c, 14), Ui.dp(c, 8), Ui.dp(c, 14), Ui.dp(c, 8));
        hex.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int d) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int d) {
            }

            @Override
            public void afterTextChanged(Editable e) {
                if (updatingHex) {
                    return;
                }
                String t = e.toString().trim();
                if (t.startsWith("#")) {
                    t = t.substring(1);
                }
                if (t.length() == 6) {
                    try {
                        int col = 0xFF000000 | (int) Long.parseLong(t, 16);
                        Color.colorToHSV(col, hsv);
                        sv.invalidate();
                        hue.invalidate();
                        updateSwatch();
                        listener.onColor(col);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        });
        row.addView(hex, Ui.lp(c, 0, Ui.WRAP, 12, 0, 1f));
        addView(row, Ui.lp(c, Ui.MATCH, Ui.WRAP, 0, 12));
        updateSwatch();
        updateHex();
    }

    /** Porta il selettore su un colore scelto altrove (senza richiamare il listener). */
    void setColor(int color) {
        Color.colorToHSV(color, hsv);
        sv.invalidate();
        hue.invalidate();
        updateSwatch();
        updateHex();
    }

    int color() {
        return Color.HSVToColor(hsv);
    }

    private void updateSwatch() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color());
        g.setCornerRadius(Ui.dp(getContext(), 12));
        g.setStroke(Ui.dp(getContext(), 1), 0x55FFFFFF);
        swatch.setBackground(g);
    }

    private void updateHex() {
        updatingHex = true;
        hex.setText(String.format(Locale.US, "#%06X", color() & 0xFFFFFF));
        updatingHex = false;
    }

    private void changed() {
        updateSwatch();
        updateHex();
        listener.onColor(color());
    }

    /** Quadrato: saturazione da sinistra a destra, luminosita' dall'alto in basso. */
    private final class SvView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float shaderHue = -1;
        private int shaderW, shaderH;

        SvView(Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE);
        }

        @Override
        protected void onDraw(Canvas cv) {
            float pad = Ui.dp(getContext(), 11);
            r.set(pad, pad, getWidth() - pad, getHeight() - pad);
            if (shaderHue != hsv[0] || shaderW != getWidth() || shaderH != getHeight()) {
                int pure = Color.HSVToColor(new float[]{hsv[0], 1f, 1f});
                Shader sat = new LinearGradient(r.left, 0, r.right, 0, Color.WHITE, pure, Shader.TileMode.CLAMP);
                Shader val = new LinearGradient(0, r.top, 0, r.bottom, Color.TRANSPARENT, Color.BLACK,
                        Shader.TileMode.CLAMP);
                p.setShader(new ComposeShader(sat, val, PorterDuff.Mode.SRC_OVER));
                shaderHue = hsv[0];
                shaderW = getWidth();
                shaderH = getHeight();
            }
            float rad = Ui.dp(getContext(), 10);
            cv.drawRoundRect(r, rad, rad, p);
            float x = r.left + hsv[1] * r.width();
            float y = r.top + (1f - hsv[2]) * r.height();
            ring.setStrokeWidth(Ui.dp(getContext(), 3));
            ring.setColor(Color.WHITE);
            cv.drawCircle(x, y, Ui.dp(getContext(), 11), ring);
            ring.setStrokeWidth(Ui.dp(getContext(), 1));
            ring.setColor(0x88000000);
            cv.drawCircle(x, y, Ui.dp(getContext(), 12), ring);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (r.width() <= 0) {
                return false;
            }
            getParent().requestDisallowInterceptTouchEvent(true);
            hsv[1] = Math.max(0f, Math.min(1f, (e.getX() - r.left) / r.width()));
            hsv[2] = 1f - Math.max(0f, Math.min(1f, (e.getY() - r.top) / r.height()));
            invalidate();
            changed();
            return true;
        }
    }

    /** Barra arcobaleno della tinta (0..360). */
    private final class HueView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        HueView(Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE);
        }

        @Override
        protected void onDraw(Canvas cv) {
            float pad = Ui.dp(getContext(), 11);
            float th = Ui.dp(getContext(), 14);
            r.set(pad, getHeight() / 2f - th / 2f, getWidth() - pad, getHeight() / 2f + th / 2f);
            int[] cols = new int[7];
            for (int i = 0; i < 7; i++) {
                cols[i] = Color.HSVToColor(new float[]{i * 60f, 1f, 1f});
            }
            p.setShader(new LinearGradient(r.left, 0, r.right, 0, cols, null, Shader.TileMode.CLAMP));
            cv.drawRoundRect(r, th / 2f, th / 2f, p);
            float x = r.left + hsv[0] / 360f * r.width();
            p.setShader(null);
            p.setColor(Color.HSVToColor(new float[]{hsv[0], 1f, 1f}));
            cv.drawCircle(x, getHeight() / 2f, Ui.dp(getContext(), 11), p);
            ring.setStrokeWidth(Ui.dp(getContext(), 3));
            ring.setColor(Color.WHITE);
            cv.drawCircle(x, getHeight() / 2f, Ui.dp(getContext(), 11), ring);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (r.width() <= 0) {
                return false;
            }
            getParent().requestDisallowInterceptTouchEvent(true);
            hsv[0] = Math.max(0f, Math.min(359.9f, (e.getX() - r.left) / r.width() * 360f));
            invalidate();
            sv.invalidate();
            changed();
            return true;
        }
    }
}
