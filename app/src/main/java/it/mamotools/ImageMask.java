package it.mamotools;

import android.content.Context;
import android.graphics.RectF;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Maschera di appoggio dell'Immagini Editor: forme disegnate sopra la cornice, mai salvate nell'immagine.
 * Le coordinate sono normalizzate (0..1) rispetto alla cornice, cosi' la stessa maschera si puo' riusare su
 * immagini di dimensioni diverse.
 */
final class ImageMask {
    static final int RECT = 0, ELLIPSE = 1, FREE = 2;

    static final class Shape {
        int type;
        float l, t, r, b;      // rettangolo ed ellisse
        float[] pts = new float[0];   // mano libera: x0,y0,x1,y1...

        Shape(int type) {
            this.type = type;
        }

        Shape copy() {
            Shape s = new Shape(type);
            s.l = l;
            s.t = t;
            s.r = r;
            s.b = b;
            s.pts = pts.clone();
            return s;
        }

        RectF bounds() {
            if (type != FREE) {
                return new RectF(Math.min(l, r), Math.min(t, b), Math.max(l, r), Math.max(t, b));
            }
            float x0 = 1, y0 = 1, x1 = 0, y1 = 0;
            for (int i = 0; i + 1 < pts.length; i += 2) {
                x0 = Math.min(x0, pts[i]);
                x1 = Math.max(x1, pts[i]);
                y0 = Math.min(y0, pts[i + 1]);
                y1 = Math.max(y1, pts[i + 1]);
            }
            return new RectF(x0, y0, x1, y1);
        }

        void move(float dx, float dy) {
            if (type == FREE) {
                for (int i = 0; i + 1 < pts.length; i += 2) {
                    pts[i] += dx;
                    pts[i + 1] += dy;
                }
            } else {
                l += dx;
                r += dx;
                t += dy;
                b += dy;
            }
        }
    }

    final ArrayList<Shape> shapes = new ArrayList<>();
    /** Rapporto larghezza/altezza della cornice quando la maschera e' stata disegnata. */
    float aspect = 1f;
    String name = "";

    ImageMask copy() {
        ImageMask m = new ImageMask();
        m.aspect = aspect;
        m.name = name;
        for (Shape s : shapes) {
            m.shapes.add(s.copy());
        }
        return m;
    }

    /** Adatta la maschera a una cornice con un altro rapporto, senza deformarla (resta centrata). */
    ImageMask fitTo(float target) {
        ImageMask m = copy();
        if (target <= 0 || aspect <= 0 || Math.abs(target - aspect) < 0.001f) {
            m.aspect = target > 0 ? target : aspect;
            return m;
        }
        float kx = 1f, ky = 1f;
        if (target > aspect) {
            kx = aspect / target;        // cornice piu' larga: la maschera si restringe in larghezza
        } else {
            ky = target / aspect;
        }
        for (Shape s : m.shapes) {
            if (s.type == FREE) {
                for (int i = 0; i + 1 < s.pts.length; i += 2) {
                    s.pts[i] = 0.5f + (s.pts[i] - 0.5f) * kx;
                    s.pts[i + 1] = 0.5f + (s.pts[i + 1] - 0.5f) * ky;
                }
            } else {
                s.l = 0.5f + (s.l - 0.5f) * kx;
                s.r = 0.5f + (s.r - 0.5f) * kx;
                s.t = 0.5f + (s.t - 0.5f) * ky;
                s.b = 0.5f + (s.b - 0.5f) * ky;
            }
        }
        m.aspect = target;
        return m;
    }

    // ------------------------------------------------------------------ file

    JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("format", "mamotools-mask");
        o.put("v", 1);
        o.put("name", name);
        o.put("aspect", (double) aspect);
        JSONArray a = new JSONArray();
        for (Shape s : shapes) {
            JSONObject j = new JSONObject();
            j.put("t", s.type);
            if (s.type == FREE) {
                JSONArray p = new JSONArray();
                for (float v : s.pts) {
                    p.put(Math.round(v * 10000f) / 10000.0);
                }
                j.put("p", p);
            } else {
                j.put("l", (double) s.l);
                j.put("tp", (double) s.t);
                j.put("r", (double) s.r);
                j.put("b", (double) s.b);
            }
            a.put(j);
        }
        o.put("shapes", a);
        return o;
    }

    static ImageMask fromJson(String text) throws JSONException {
        JSONObject o = new JSONObject(text);
        if (!"mamotools-mask".equals(o.optString("format"))) {
            throw new JSONException("non e' una maschera");
        }
        ImageMask m = new ImageMask();
        m.name = o.optString("name", "");
        m.aspect = (float) o.optDouble("aspect", 1.0);
        if (!(m.aspect > 0.05f)) {
            m.aspect = 1f;
        }
        JSONArray a = o.optJSONArray("shapes");
        if (a != null) {
            for (int i = 0; i < a.length(); i++) {
                JSONObject j = a.getJSONObject(i);
                int t = j.optInt("t", RECT);
                Shape s = new Shape(t);
                if (t == FREE) {
                    JSONArray p = j.optJSONArray("p");
                    if (p == null || p.length() < 6) {
                        continue;
                    }
                    s.pts = new float[p.length() - p.length() % 2];
                    for (int k = 0; k < s.pts.length; k++) {
                        s.pts[k] = (float) p.getDouble(k);
                    }
                } else {
                    s.l = (float) j.optDouble("l", 0);
                    s.t = (float) j.optDouble("tp", 0);
                    s.r = (float) j.optDouble("r", 1);
                    s.b = (float) j.optDouble("b", 1);
                }
                m.shapes.add(s);
            }
        }
        return m;
    }

    String summary() {
        int r = 0, e = 0, f = 0;
        for (Shape s : shapes) {
            if (s.type == RECT) {
                r++;
            } else if (s.type == ELLIPSE) {
                e++;
            } else {
                f++;
            }
        }
        StringBuilder sb = new StringBuilder();
        if (r > 0) {
            sb.append(r).append(r == 1 ? " rettangolo" : " rettangoli");
        }
        if (e > 0) {
            sb.append(sb.length() > 0 ? ", " : "").append(e).append(e == 1 ? " ellisse" : " ellissi");
        }
        if (f > 0) {
            sb.append(sb.length() > 0 ? ", " : "").append(f).append(f == 1 ? " forma libera" : " forme libere");
        }
        return (sb.length() == 0 ? "vuota" : sb.toString()) + String.format(Locale.US, " · cornice %.2f:1", aspect);
    }

    // ------------------------------------------------------------------ libreria interna

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "imgmasks");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    static List<File> saved(Context c) {
        File[] fs = dir(c).listFiles((d, n) -> n.endsWith(".json"));
        List<File> l = new ArrayList<>();
        if (fs != null) {
            l.addAll(Arrays.asList(fs));
        }
        l.sort(Comparator.comparingLong(File::lastModified).reversed());
        return l;
    }

    static File save(Context c, ImageMask m, String name) throws IOException, JSONException {
        m.name = name;
        File f = new File(dir(c), System.currentTimeMillis() + ".json");
        try (FileOutputStream os = new FileOutputStream(f)) {
            os.write(m.toJson().toString().getBytes(StandardCharsets.UTF_8));
        }
        return f;
    }

    static ImageMask read(File f) throws IOException, JSONException {
        byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
        return fromJson(new String(b, StandardCharsets.UTF_8));
    }
}
