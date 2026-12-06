package it.mamotools;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.util.List;

/** Effetti e testi applicabili a un tratto del video (usati in anteprima e nell'esportazione). */
final class VideoFx {

    private VideoFx() {
    }

    static final String[] EFFECT_NAMES = {"Bianco e nero", "Seppia", "Negativo", "Vintage", "Vignettatura",
            "Sfocatura", "Pixel", "Vivido", "Appare dal nero", "Sparisce al nero", "Zoom avanti", "Glitch RGB", "Schermo CRT", "VHS", "Zoom", "Fisheye",
            "Freddo", "Caldo", "Specchio orizzontale", "Specchio verticale", "Videocamera vintage"};
    static final String[] EFFECT_ICONS = {"◐", "🟤", "◑", "📽", "◉", "🌫", "▦", "🌈", "⬆", "⬇", "🔍", "📺", "🖥", "📼", "⤢", "🐟", "❄", "🔥", "↔", "↕", "📹"};
    /** Se l'effetto ha un'intensita' regolabile. */
    static final boolean[] EFFECT_HAS_K = {true, true, true, true, true, true, true, true, false, false, true, true, true, true, false, true, true, true, false, false, true};
    /** Effetti non piu' proposti nell'elenco ("Zoom avanti" e' un caso dello Zoom e viene convertito). */
    static boolean isHidden(int effect) {
        return effect == 10;
    }

    static final int EFFECT_CRT = 12, EFFECT_VHS = 13, EFFECT_ZOOM = 14, EFFECT_FISH = 15, EFFECT_CAM = 20;
    static final String[] VHS_DEFAULT = {"PLAY ▶", "VHS", "01:35\nSEP. 03 1985", ""};

    // Gli indici 0..7 sono quelli storici (i progetti salvati li usano): i nuovi si aggiungono in fondo.
    static final String[] FONT_NAMES = {"Normale", "Condensato", "Sottile", "Nero", "Serif", "Macchina",
            "Corsivo", "Informale", "Medio", "Maiuscoletto", "Bebas", "Anton", "Oswald", "Playfair", "Cinzel",
            "Abril", "Pacifico", "Lobster", "Caveat", "Righteous", "Bangers", "Orbitron", "Pixel", "Monoton",
            "Creepster"};
    static final String[] FONT_FAMILY = {"sans-serif", "sans-serif-condensed", "sans-serif-light",
            "sans-serif-black", "serif", "monospace", "cursive", "casual", "sans-serif-medium",
            "sans-serif-smallcaps", null, null, null, null, null, null, null, null, null, null, null, null, null,
            null, null};
    /** File in assets/fonts per i caratteri inclusi nell'app (null = carattere di sistema). */
    static final String[] FONT_FILE = {null, null, null, null, null, null, null, null, null, null,
            "bebas", "anton", "oswald", "playfair", "cinzel", "abril", "pacifico", "lobster", "caveat",
            "righteous", "bangers", "orbitron", "pixel", "monoton", "creepster"};
    /** Gruppi mostrati nella scelta del carattere: titolo e indici dei font. */
    static final String[] FONT_GROUPS = {"Base", "Titoli", "Eleganti", "A mano", "Tecnici e fantasia"};
    static final int[][] FONT_GROUP_ITEMS = {{0, 8, 1, 2, 3, 9}, {10, 11, 12, 20, 19}, {4, 13, 14, 15},
            {6, 7, 16, 17, 18}, {5, 21, 22, 23, 24}};

    private static android.content.res.AssetManager assets;
    private static final Typeface[] FILE_CACHE = new Typeface[FONT_NAMES.length];

    /** Serve per caricare i caratteri inclusi nell'app; si chiama all'apertura dell'editor. */
    static void init(android.content.Context c) {
        if (c != null) {
            assets = c.getApplicationContext().getAssets();
        }
    }

    /** Il carattere base (senza grassetto/corsivo) del font numero i. */
    static Typeface base(int i) {
        if (i < 0 || i >= FONT_NAMES.length) {
            i = 0;
        }
        if (FONT_FILE[i] != null) {
            if (FILE_CACHE[i] == null && assets != null) {
                try {
                    FILE_CACHE[i] = Typeface.createFromAsset(assets, "fonts/" + FONT_FILE[i] + ".ttf");
                } catch (Exception ignored) {
                }
            }
            if (FILE_CACHE[i] != null) {
                return FILE_CACHE[i];
            }
            return Typeface.create("sans-serif", Typeface.NORMAL);
        }
        return Typeface.create(FONT_FAMILY[i], Typeface.NORMAL);
    }

    static final int[] SWATCHES = {0xFFFFFFFF, 0xFF000000, 0xFFFFD54F, 0xFFFF6B6B, 0xFFFF8A65, 0xFF66BB6A,
            0xFF4DD0E1, 0xFF42A5F5, 0xFFBA68C8, 0xFFF48FB1};

    static final class Item {
        boolean isText;
        long startUs, endUs;
        // effetto
        int effect = 0;
        float intensity = 0.8f;
        // testo
        String text = "Testo";
        int font = 0;
        boolean bold = true, italic = false;
        float sizeFrac = 0.09f;   // altezza del carattere rispetto all'altezza del video
        int color = 0xFFFFFFFF;
        boolean outline = true, shadow = false, box = false;
        float x = 0.5f, y = 0.8f; // centro, in frazione del fotogramma visualizzato
        boolean crtWarp = false;  // effetto CRT: distorsioni (curvatura, tremolio, disturbo)
        int crtBars = 0;          // effetto CRT: quante fasce scure scorrono (0 = nessuna)
        float crtBarSpeed = 0.35f; // effetto CRT: velocita' delle fasce (giri dello schermo al secondo)
        // effetto VHS
        boolean vhsDist = true;   // distorsione dell'immagine
        boolean vhsText = true;   // scritte negli angoli
        String[] vhsTxt = VHS_DEFAULT.clone(); // alto-sinistra, alto-destra, basso-sinistra, basso-destra
        float vhsSize = 0.07f;
        int vhsColor = 0xFFFFFFFF;
        // testo generato da un effetto VHS (non salvato dall'utente)
        boolean vhs = false, vhsJit = false;
        int align = -1;           // -1 = a sinistra, 1 = a destra
        float ay = 0f;            // 0 = in alto, 1 = in basso
        int salt = 0;
        boolean blink = false;    // la scritta lampeggia (usato da Rewind / Fast forward)
        // VHS: 0 = normale, 1 = Rewind, 2 = Fast forward
        int vhsMode = 0;
        boolean vhsBlink = true;  // scritta REWIND / FAST FORWARD lampeggiante
        boolean vhsPlay = true;   // alla fine compare "PLAY"
        // videocamera vintage (tutti 0..1)
        float camWarm = 0.6f, camSoft = 0.5f, camBleed = 0.5f, camGlow = 0.4f, camGrain = 0.4f, camLines = 0.3f, camJit = 0f;
        boolean camDate = false;
        String camDateText = "";  // vuoto = data di oggi
        float fishD = 1f;         // diametro dell'obiettivo fisheye (1 = altezza del fotogramma)
        boolean vhsBlue = true;   // rewind/fast forward con dominante blu
        // zoom dinamico: {zoom iniziale, zoom finale, punto x, punto y, morbido}
        float[] zoom = {1f, 1.5f, 0.5f, 0.5f, 1f};
        long vhsPlayUs = 2000000L; // per quanto resta visibile "PLAY"
        // animazione dei testi: comparsa, scomparsa (vedi IN_NAMES / OUT_NAMES) e movimento continuo (LOOP_NAMES)
        int animIn = 1, animOut = 1, animLoop = 0;
        long animInMs = 250, animOutMs = 250;

        Item copy() {
            Item i = new Item();
            i.isText = isText;
            i.startUs = startUs;
            i.endUs = endUs;
            i.effect = effect;
            i.intensity = intensity;
            i.text = text;
            i.font = font;
            i.bold = bold;
            i.italic = italic;
            i.sizeFrac = sizeFrac;
            i.color = color;
            i.outline = outline;
            i.shadow = shadow;
            i.box = box;
            i.x = x;
            i.y = y;
            i.crtWarp = crtWarp;
            i.crtBars = crtBars;
            i.crtBarSpeed = crtBarSpeed;
            i.vhsDist = vhsDist;
            i.vhsText = vhsText;
            i.vhsTxt = vhsTxt.clone();
            i.vhsSize = vhsSize;
            i.vhsColor = vhsColor;
            i.vhs = vhs;
            i.vhsJit = vhsJit;
            i.align = align;
            i.ay = ay;
            i.salt = salt;
            i.blink = blink;
            i.vhsMode = vhsMode;
            i.vhsBlink = vhsBlink;
            i.vhsPlay = vhsPlay;
            i.vhsPlayUs = vhsPlayUs;
            i.vhsBlue = vhsBlue;
            i.fishD = fishD;
            i.camWarm = camWarm;
            i.camSoft = camSoft;
            i.camBleed = camBleed;
            i.camGlow = camGlow;
            i.camGrain = camGrain;
            i.camLines = camLines;
            i.camJit = camJit;
            i.camDate = camDate;
            i.camDateText = camDateText;
            i.zoom = zoom.clone();
            i.animIn = animIn;
            i.animOut = animOut;
            i.animLoop = animLoop;
            i.animInMs = animInMs;
            i.animOutMs = animOutMs;
            return i;
        }

        org.json.JSONObject toJson() throws org.json.JSONException {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("isText", isText);
            o.put("startUs", startUs);
            o.put("endUs", endUs);
            o.put("effect", effect);
            o.put("intensity", intensity);
            o.put("text", text);
            o.put("font", font);
            o.put("bold", bold);
            o.put("italic", italic);
            o.put("sizeFrac", sizeFrac);
            o.put("color", color);
            o.put("outline", outline);
            o.put("shadow", shadow);
            o.put("box", box);
            o.put("x", x);
            o.put("y", y);
            o.put("crtWarp", crtWarp);
            o.put("crtBars", crtBars);
            o.put("crtBarSpeed", crtBarSpeed);
            o.put("vhsDist", vhsDist);
            o.put("vhsText", vhsText);
            org.json.JSONArray a = new org.json.JSONArray();
            for (String t : vhsTxt) {
                a.put(t);
            }
            o.put("vhsTxt", a);
            o.put("vhsSize", vhsSize);
            o.put("vhsColor", vhsColor);
            o.put("vhsMode", vhsMode);
            o.put("vhsBlink", vhsBlink);
            o.put("vhsPlay", vhsPlay);
            o.put("vhsPlayUs", vhsPlayUs);
            o.put("vhsBlue", vhsBlue);
            o.put("fishD", (double) fishD);
            o.put("camWarm", (double) camWarm);
            o.put("camSoft", (double) camSoft);
            o.put("camBleed", (double) camBleed);
            o.put("camGlow", (double) camGlow);
            o.put("camGrain", (double) camGrain);
            o.put("camLines", (double) camLines);
            o.put("camJit", (double) camJit);
            o.put("camDate", camDate);
            o.put("camDateText", camDateText == null ? "" : camDateText);
            org.json.JSONArray za = new org.json.JSONArray();
            for (float f : zoom) {
                za.put((double) f);
            }
            o.put("zoom", za);
            o.put("animIn", animIn);
            o.put("animOut", animOut);
            o.put("animLoop", animLoop);
            o.put("animInMs", animInMs);
            o.put("animOutMs", animOutMs);
            return o;
        }

        static Item fromJson(org.json.JSONObject o) {
            Item i = new Item();
            i.isText = o.optBoolean("isText", i.isText);
            i.startUs = o.optLong("startUs", 0);
            i.endUs = o.optLong("endUs", 0);
            i.effect = o.optInt("effect", i.effect);
            i.intensity = (float) o.optDouble("intensity", i.intensity);
            i.text = o.optString("text", i.text);
            i.font = o.optInt("font", i.font);
            i.bold = o.optBoolean("bold", i.bold);
            i.italic = o.optBoolean("italic", i.italic);
            i.sizeFrac = (float) o.optDouble("sizeFrac", i.sizeFrac);
            i.color = o.optInt("color", i.color);
            i.outline = o.optBoolean("outline", i.outline);
            i.shadow = o.optBoolean("shadow", i.shadow);
            i.box = o.optBoolean("box", i.box);
            i.x = (float) o.optDouble("x", i.x);
            i.y = (float) o.optDouble("y", i.y);
            i.crtWarp = o.optBoolean("crtWarp", i.crtWarp);
            i.crtBars = o.optInt("crtBars", i.crtBars);
            i.crtBarSpeed = (float) o.optDouble("crtBarSpeed", i.crtBarSpeed);
            i.vhsDist = o.optBoolean("vhsDist", i.vhsDist);
            i.vhsText = o.optBoolean("vhsText", i.vhsText);
            org.json.JSONArray a = o.optJSONArray("vhsTxt");
            if (a != null) {
                for (int k = 0; k < 4 && k < a.length(); k++) {
                    i.vhsTxt[k] = a.optString(k, "");
                }
            }
            i.vhsSize = (float) o.optDouble("vhsSize", i.vhsSize);
            i.vhsColor = o.optInt("vhsColor", i.vhsColor);
            i.vhsMode = o.optInt("vhsMode", 0);
            i.vhsBlink = o.optBoolean("vhsBlink", true);
            i.vhsPlay = o.optBoolean("vhsPlay", true);
            i.vhsPlayUs = o.optLong("vhsPlayUs", 2000000L);
            i.vhsBlue = o.optBoolean("vhsBlue", true);
            i.fishD = (float) o.optDouble("fishD", 1.0);
            i.camWarm = (float) o.optDouble("camWarm", 0.6);
            i.camSoft = (float) o.optDouble("camSoft", 0.5);
            i.camBleed = (float) o.optDouble("camBleed", 0.5);
            i.camGlow = (float) o.optDouble("camGlow", 0.4);
            i.camGrain = (float) o.optDouble("camGrain", 0.4);
            i.camLines = (float) o.optDouble("camLines", 0.3);
            i.camJit = (float) o.optDouble("camJit", 0.0);
            i.camDate = o.optBoolean("camDate", false);
            i.camDateText = o.optString("camDateText", "");
            org.json.JSONArray za = o.optJSONArray("zoom");
            if (za != null && za.length() >= 5) {
                for (int k = 0; k < 5; k++) {
                    i.zoom[k] = (float) za.optDouble(k, i.zoom[k]);
                }
            }
            i.animIn = o.optInt("animIn", 1);
            i.animOut = o.optInt("animOut", 1);
            i.animLoop = o.optInt("animLoop", 0);
            i.animInMs = o.optLong("animInMs", 250);
            i.animOutMs = o.optLong("animOutMs", 250);
            if (!i.isText && i.effect == 10) {
                // il vecchio "Zoom avanti" e' uno Zoom dal centro, lineare, da 1x a 1+0,5*intensita'
                i.effect = EFFECT_ZOOM;
                i.zoom = new float[]{1f, 1f + 0.5f * i.intensity, 0.5f, 0.5f, 0f};
            }
            return i;
        }

        boolean activeAt(long us) {
            if (us < startUs || us >= endUs) {
                return false;
            }
            // scritta lampeggiante: visibile 0,4 s, spenta 0,4 s
            return !blink || ((us - startUs) / 400000L) % 2 == 0;
        }

        String label() {
            String t = isText ? "Testo “" + (text.length() > 18 ? text.substring(0, 18) + "…" : text.replace('\n', ' ')) + "”"
                    : EFFECT_NAMES[effect];
            return t;
        }
    }

    static final String[] IN_NAMES = {"Nessuna", "Dissolvenza", "Sale dal basso", "Scende dall'alto", "Da sinistra",
            "Da destra", "Ingrandisce", "Rimpicciolisce", "Rimbalzo"};
    static final String[] OUT_NAMES = {"Nessuna", "Dissolvenza", "Scende in basso", "Sale in alto", "Verso sinistra",
            "Verso destra", "Rimpicciolisce", "Ingrandisce"};
    static final String[] LOOP_NAMES = {"Nessuno", "Fluttua", "Pulsa", "Ondeggia", "Tremolio", "Lampeggia",
            "Zoom lento", "Sale piano"};

    private static float easeOut(float x) {
        float q = 1f - x;
        return 1f - q * q * q;
    }

    private static float easeBack(float x) {
        float c1 = 1.70158f, c3 = c1 + 1f, q = x - 1f;
        return 1f + c3 * q * q * q + c1 * q * q;
    }

    /**
     * Animazione di un testo all'istante t: out = {spostamento x, spostamento y (frazioni dello schermo
     * mostrato), ingrandimento, opacita'}.
     */
    static void textAnim(Item it, long tUs, float[] out) {
        out[0] = 0f;
        out[1] = 0f;
        out[2] = 1f;
        out[3] = 1f;
        if (it.vhs) {
            return;
        }
        long dur = Math.max(1, it.endUs - it.startUs);
        long inUs = it.animIn == 0 ? 0 : it.animInMs * 1000L, outUs = it.animOut == 0 ? 0 : it.animOutMs * 1000L;
        if (inUs + outUs > dur) {
            float f = dur / (float) (inUs + outUs);
            inUs = (long) (inUs * f);
            outUs = (long) (outUs * f);
        }
        float al = 1f, sc = 1f, dx = 0f, dy = 0f;
        if (inUs > 0 && tUs - it.startUs < inUs) {
            float p = Math.max(0f, Math.min(1f, (tUs - it.startUs) / (float) inUs));
            float e = easeOut(p);
            switch (it.animIn) {
                case 1:
                    al = p;
                    break;
                case 2:
                    dy += 0.15f * (1f - e);
                    al = e;
                    break;
                case 3:
                    dy -= 0.15f * (1f - e);
                    al = e;
                    break;
                case 4:
                    dx -= 0.25f * (1f - e);
                    al = e;
                    break;
                case 5:
                    dx += 0.25f * (1f - e);
                    al = e;
                    break;
                case 6:
                    sc = 0.3f + 0.7f * e;
                    al = e;
                    break;
                case 7:
                    sc = 1.8f - 0.8f * e;
                    al = e;
                    break;
                case 8:
                    sc = Math.max(0.01f, easeBack(p));
                    al = Math.min(1f, p * 4f);
                    break;
                default:
                    break;
            }
        }
        if (outUs > 0 && it.endUs - tUs < outUs) {
            float q = Math.max(0f, Math.min(1f, (it.endUs - tUs) / (float) outUs));
            float e = easeOut(q);
            switch (it.animOut) {
                case 1:
                    al *= q;
                    break;
                case 2:
                    dy += 0.15f * (1f - e);
                    al *= e;
                    break;
                case 3:
                    dy -= 0.15f * (1f - e);
                    al *= e;
                    break;
                case 4:
                    dx -= 0.25f * (1f - e);
                    al *= e;
                    break;
                case 5:
                    dx += 0.25f * (1f - e);
                    al *= e;
                    break;
                case 6:
                    sc *= 0.3f + 0.7f * e;
                    al *= e;
                    break;
                case 7:
                    sc *= 1.8f - 0.8f * e;
                    al *= e;
                    break;
                default:
                    break;
            }
        }
        float te = (tUs - it.startUs) / 1e6f, tp = (tUs - it.startUs) / (float) dur;
        double w = 2 * Math.PI;
        switch (it.animLoop) {
            case 1:
                dy += 0.018f * (float) Math.sin(w * te / 2.2);
                break;
            case 2:
                sc *= 1f + 0.06f * (float) Math.sin(w * te / 1.1);
                break;
            case 3:
                dx += 0.025f * (float) Math.sin(w * te / 2.6);
                break;
            case 4: {
                long step = tUs / 45000L;
                dx += (hash1(step * 7 + 1) - 0.5f) * 0.010f;
                dy += (hash1(step * 13 + 5) - 0.5f) * 0.010f;
                break;
            }
            case 5:
                if (((long) (te / 0.5f)) % 2 != 0) {
                    al = 0f;
                }
                break;
            case 6:
                sc *= 1f + 0.18f * tp;
                break;
            case 7:
                dy -= 0.07f * tp;
                break;
            default:
                break;
        }
        out[0] = dx;
        out[1] = dy;
        out[2] = sc;
        out[3] = Math.max(0f, Math.min(1f, al));
    }

    static boolean hasAny(List<Item> l) {
        return l != null && !l.isEmpty();
    }

    // ------------------------------------------------------------------ parametri degli effetti

    static final int U_GRAY = 0, U_SEPIA = 1, U_INV = 2, U_VIG = 3, U_BLUR = 4, U_PIX = 5, U_SAT = 6, U_CON = 7,
            U_FADE = 8, U_SPLIT = 9, U_ZOOM = 10, U_CRT = 11, U_WARP = 12, U_BARS = 13, U_BSPD = 14, U_VHS = 15, U_RW = 16, U_RWDIR = 17, U_RWBLUE = 18, U_ZX = 19, U_ZY = 20, U_FISH = 21, U_COOL = 22, U_WARM = 23, U_MIRH = 24, U_MIRV = 25, U_FISHD = 26,
            U_CAM = 27, U_CSOFT = 28, U_CBLEED = 29, U_CGLOW = 30, U_CGRAIN = 31, U_CLINES = 32, U_CJIT = 33, U_COUNT = 34;

    /** Calcola i parametri dello shader per l'istante t combinando gli effetti attivi. */
    static void uniforms(List<Item> items, long tUs, float[] u) {
        u[U_GRAY] = 0;
        u[U_SEPIA] = 0;
        u[U_INV] = 0;
        u[U_VIG] = 0;
        u[U_BLUR] = 0;
        u[U_PIX] = 0;
        u[U_SAT] = 1;
        u[U_CON] = 1;
        u[U_FADE] = 1;
        u[U_SPLIT] = 0;
        u[U_ZOOM] = 1;
        u[U_CRT] = 0;
        u[U_WARP] = 0;
        u[U_BARS] = 0;
        u[U_BSPD] = 0;
        u[U_VHS] = 0;
        u[U_RW] = 0;
        u[U_RWDIR] = 0;
        u[U_RWBLUE] = 0;
        u[U_FISH] = 0;
        u[U_FISHD] = 1;
        u[U_CAM] = 0;
        u[U_CSOFT] = 0;
        u[U_CBLEED] = 0;
        u[U_CGLOW] = 0;
        u[U_CGRAIN] = 0;
        u[U_CLINES] = 0;
        u[U_CJIT] = 0;
        u[U_COOL] = 0;
        u[U_WARM] = 0;
        u[U_MIRH] = 0;
        u[U_MIRV] = 0;
        u[U_ZX] = 0.5f;
        u[U_ZY] = 0.5f;
        if (items == null) {
            return;
        }
        for (Item it : items) {
            if (it.isText || !it.activeAt(tUs)) {
                continue;
            }
            float k = it.intensity;
            float p = (tUs - it.startUs) / (float) Math.max(1, it.endUs - it.startUs);
            switch (it.effect) {
                case 0:
                    u[U_GRAY] = Math.max(u[U_GRAY], k);
                    break;
                case 1:
                    u[U_SEPIA] = Math.max(u[U_SEPIA], k);
                    break;
                case 2:
                    u[U_INV] = Math.max(u[U_INV], k);
                    break;
                case 3:
                    u[U_SEPIA] = Math.max(u[U_SEPIA], 0.55f * k);
                    u[U_VIG] = Math.max(u[U_VIG], 0.75f * k);
                    u[U_CON] *= 1 + 0.12f * k;
                    break;
                case 4:
                    u[U_VIG] = Math.max(u[U_VIG], k);
                    break;
                case 5:
                    u[U_BLUR] = Math.max(u[U_BLUR], k);
                    break;
                case 6:
                    u[U_PIX] = Math.max(u[U_PIX], k);
                    break;
                case 7:
                    u[U_SAT] *= 1 + k;
                    u[U_CON] *= 1 + 0.2f * k;
                    break;
                case 8:
                    u[U_FADE] *= p * p * (3 - 2 * p);
                    break;
                case 9:
                    u[U_FADE] *= 1 - p * p * (3 - 2 * p);
                    break;
                case 10:
                    u[U_ZOOM] *= 1 + 0.5f * k * p;
                    break;
                case 11:
                    u[U_SPLIT] = Math.max(u[U_SPLIT], k);
                    break;
                case 12:
                    u[U_CRT] = Math.max(u[U_CRT], k);
                    if (it.crtWarp) {
                        u[U_WARP] = 1;
                    }
                    u[U_BARS] = Math.max(u[U_BARS], it.crtBars);
                    u[U_BSPD] = Math.max(u[U_BSPD], it.crtBarSpeed);
                    break;
                case 13:
                    if (it.vhsDist) {
                        u[U_VHS] = Math.max(u[U_VHS], k);
                    }
                    if (it.vhsMode != 0) {
                        u[U_RW] = Math.max(u[U_RW], k);
                        u[U_RWDIR] = it.vhsMode == 1 ? -1f : 1f;
                        u[U_RWBLUE] = it.vhsBlue ? 1f : 0f;
                    }
                    break;
                case 15:
                    u[U_FISH] = Math.max(u[U_FISH], k);
                    u[U_FISHD] = Math.max(0.3f, Math.min(2f, it.fishD));
                    break;
                case 16:
                    u[U_COOL] = Math.max(u[U_COOL], k);
                    break;
                case 17:
                    u[U_WARM] = Math.max(u[U_WARM], k);
                    break;
                case 18:
                    u[U_MIRH] = 1;
                    break;
                case 19:
                    u[U_MIRV] = 1;
                    break;
                case 20:
                    u[U_CAM] = Math.max(u[U_CAM], k);
                    u[U_WARM] = Math.max(u[U_WARM], k * it.camWarm);
                    u[U_SAT] *= 1f - 0.18f * k;
                    u[U_CON] *= 1f - 0.10f * k;
                    u[U_VIG] = Math.max(u[U_VIG], 0.25f * k);
                    u[U_CSOFT] = Math.max(u[U_CSOFT], k * it.camSoft);
                    u[U_CBLEED] = Math.max(u[U_CBLEED], k * it.camBleed);
                    u[U_CGLOW] = Math.max(u[U_CGLOW], k * it.camGlow);
                    u[U_CGRAIN] = Math.max(u[U_CGRAIN], k * it.camGrain);
                    u[U_CLINES] = Math.max(u[U_CLINES], k * it.camLines);
                    u[U_CJIT] = Math.max(u[U_CJIT], k * it.camJit);
                    break;
                case 14:
                    u[U_ZOOM] *= zoomAt(it.zoom[0], it.zoom[1], it.zoom[4] >= 0.5f, p);
                    u[U_ZX] = it.zoom[2];
                    u[U_ZY] = it.zoom[3];
                    break;
                default:
                    break;
            }
        }
    }

    // ------------------------------------------------------------------ scritte VHS

    /** Aggiunge alla lista i testi generati dagli effetti VHS (uno per ogni scritta non vuota). */
    static List<Item> expandVhs(List<Item> in) {
        if (in == null) {
            return null;
        }
        boolean any = false;
        for (Item i : in) {
            if (!i.isText && i.effect == EFFECT_VHS && (i.vhsText || (i.vhsMode != 0 && i.vhsPlay))) {
                any = true;
            }
            if (!i.isText && i.effect == EFFECT_CAM && i.camDate) {
                any = true;
            }
        }
        if (!any) {
            return in;
        }
        List<Item> out = new java.util.ArrayList<>(in);
        for (Item i : in) {
            if (!i.isText && i.effect == EFFECT_CAM && i.camDate) {
                Item t = new Item();
                t.isText = true;
                t.vhs = true;
                t.vhsJit = i.camJit > 0f;
                t.startUs = i.startUs;
                t.endUs = i.endUs;
                String ds = i.camDateText == null ? "" : i.camDateText.trim();
                if (ds.isEmpty()) {
                    ds = new java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.ENGLISH)
                            .format(new java.util.Date()).toUpperCase(java.util.Locale.ENGLISH);
                }
                t.text = ds;
                t.sizeFrac = 0.045f;
                t.color = 0xFFFF9A2E;
                t.align = 1;
                t.ay = 1f;
                t.salt = 7;
                out.add(t);
            }
            if (i.isText || i.effect != EFFECT_VHS) {
                continue;
            }
            if (i.vhsMode != 0) {
                if (i.vhsText) {
                    Item t = new Item();
                    t.isText = true;
                    t.vhs = true;
                    t.vhsJit = i.vhsDist;
                    t.blink = i.vhsBlink;
                    t.startUs = i.startUs;
                    t.endUs = i.endUs;
                    t.text = i.vhsMode == 1 ? "REWIND ◀◀" : "FAST FORWARD ▶▶";
                    t.sizeFrac = i.vhsSize;
                    t.color = i.vhsColor;
                    t.align = -1;
                    t.ay = 0f;
                    t.salt = 1;
                    out.add(t);
                }
                if (i.vhsPlay && i.vhsPlayUs > 0) {
                    Item t = new Item();
                    t.isText = true;
                    t.vhs = true;
                    t.vhsJit = false;
                    t.startUs = i.endUs;
                    t.endUs = i.endUs + i.vhsPlayUs;
                    t.text = "PLAY ▶";
                    t.sizeFrac = i.vhsSize;
                    t.color = i.vhsColor;
                    t.align = -1;
                    t.ay = 0f;
                    t.salt = 2;
                    out.add(t);
                }
                continue;
            }
            if (!i.vhsText) {
                continue;
            }
            for (int k = 0; k < 4; k++) {
                String s = i.vhsTxt[k];
                if (s == null || s.trim().isEmpty()) {
                    continue;
                }
                Item t = new Item();
                t.isText = true;
                t.vhs = true;
                t.vhsJit = i.vhsDist;
                t.startUs = i.startUs;
                t.endUs = i.endUs;
                t.text = s;
                t.sizeFrac = i.vhsSize;
                t.color = i.vhsColor;
                t.align = k % 2 == 0 ? -1 : 1;
                t.ay = k < 2 ? 0f : 1f;
                t.salt = k + 1;
                out.add(t);
            }
        }
        return out;
    }

    /** Centro del testo (frazione del fotogramma visualizzato); bw/bh = dimensioni della bitmap in pixel. */
    static void center(Item o, float bw, float bh, float dispW, float dispH, float[] out) {
        if (!o.vhs) {
            out[0] = o.x;
            out[1] = o.y;
            return;
        }
        float mx = 0.06f, my = 0.07f;
        float hw = bw / dispW / 2f, hh = bh / dispH / 2f;
        out[0] = o.align < 0 ? mx + hw : 1 - mx - hw;
        out[1] = o.ay < 0.5f ? my + hh : 1 - my - hh;
    }

    static float hash1(long n) {
        long x = n * 0x9E3779B97F4A7C15L;
        x ^= x >>> 29;
        x *= 0xBF58476D1CE4E5B9L;
        x ^= x >>> 32;
        return (x & 0xFFFFFF) / 16777216f;
    }

    /** Spostamento orizzontale (frazione della larghezza) delle scritte VHS: tremolio e ogni tanto uno strappo. */
    static float vhsJitter(long us, int salt) {
        long step = us / 40000L;
        float a = (hash1(step * 31 + salt) - 0.5f) * 0.004f;
        float b = 0f;
        if (us % 1300000L < 120000L && hash1(us / 1300000L * 17 + salt) > 0.45f) {
            b = (hash1(step * 13 + salt * 5) - 0.5f) * 0.05f;
        }
        return a + b;
    }

    /** Scritta a "pixel grossi" come i vecchi videoregistratori: carattere a bassa risoluzione ingrandito. */
    private static Bitmap renderVhs(Item o, int dispW, int dispH, int rotationDeg) {
        // i "pixel" delle scritte seguono la risoluzione dei vecchi VHS (circa 240 righe), ma non possono
        // essere piu' grandi di un sedicesimo dell'altezza del carattere, altrimenti le scritte piccole
        // diventano illeggibili: piu' il testo e' piccolo, piu' i pixel si infittiscono
        float textPx = Math.max(1f, o.sizeFrac * dispH);
        int cell = Math.max(1, Math.min(Math.round(dispH / 240f), (int) Math.floor(textPx / 16f)));
        float fs = Math.max(8f, textPx / cell);
        Paint p = new Paint();
        p.setAntiAlias(false);
        p.setTypeface(Typeface.create("monospace", Typeface.BOLD));
        p.setTextSize(fs);
        String[] lines = (o.text == null ? " " : o.text).split("\n", -1);
        Paint.FontMetrics fm = p.getFontMetrics();
        float lh = fm.descent - fm.ascent;
        float wmax = 1;
        float[] lw = new float[lines.length];
        for (int i = 0; i < lines.length; i++) {
            lw[i] = p.measureText(lines[i]);
            wmax = Math.max(wmax, lw[i]);
        }
        int pad = 3;
        int sw = (int) Math.ceil(wmax) + 2 * pad, sh = (int) Math.ceil(lh * lines.length) + 2 * pad;
        Bitmap base = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(base);
        for (int pass = 0; pass < 3; pass++) {
            if (pass == 1 && !o.vhsJit) {
                continue;
            }
            p.setColor(pass == 0 ? 0xB0000000 : pass == 1 ? 0x80FF2060 : o.color);
            float dx = pass == 0 ? 1 : pass == 1 ? 1 : 0, dy = pass == 0 ? 1 : 0;
            for (int i = 0; i < lines.length; i++) {
                float x = o.align < 0 ? pad : sw - pad - lw[i];
                c.drawText(lines[i], x + dx, pad - fm.ascent + i * lh + dy, p);
            }
        }
        Bitmap src = base;
        if (o.vhsJit) {
            Bitmap w = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
            Canvas wc = new Canvas(w);
            int seed = (o.text == null ? 0 : o.text.hashCode()) + o.salt * 101;
            for (int y = 0; y < sh; y++) {
                int d = 0;
                if (hash1(y * 91L + seed) > 0.88f) {
                    d = hash1(y * 53L + seed) > 0.5f ? 1 : -1;
                }
                wc.drawBitmap(base, new android.graphics.Rect(0, y, sw, y + 1),
                        new android.graphics.Rect(d, y, sw + d, y + 1), null);
            }
            base.recycle();
            src = w;
        }
        Bitmap bm = Bitmap.createScaledBitmap(src, sw * cell, sh * cell, false);
        if (bm != src) {
            src.recycle();
        }
        int rot = ((360 - rotationDeg) % 360 + 360) % 360;
        if (rot != 0) {
            Matrix m = new Matrix();
            m.postRotate(rot);
            Bitmap r = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
            bm.recycle();
            return r;
        }
        return bm;
    }

    // ------------------------------------------------------------------ testo

    static Typeface typeface(Item o) {
        int style = (o.bold ? Typeface.BOLD : 0) | (o.italic ? Typeface.ITALIC : 0);
        try {
            return Typeface.create(base(o.font), style);
        } catch (Exception e) {
            return Typeface.defaultFromStyle(style);
        }
    }

    /**
     * Disegna il testo in una bitmap trasparente. dispW/dispH = dimensioni del video visualizzato;
     * rotationDeg = rotazione memorizzata nel file: la bitmap viene ruotata al contrario perche' il
     * lettore la ripristini dritta.
     */
    static Bitmap render(Item o, int dispW, int dispH, int rotationDeg) {
        if (o.vhs) {
            return renderVhs(o, dispW, dispH, rotationDeg);
        }
        float px = Math.max(8f, o.sizeFrac * dispH);
        TextPaint fill = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        fill.setTypeface(typeface(o));
        fill.setTextSize(px);
        fill.setColor(o.color);
        if (o.shadow) {
            fill.setShadowLayer(px * 0.09f, px * 0.06f, px * 0.06f, 0xCC000000);
        }
        TextPaint stroke = new TextPaint(fill);
        stroke.clearShadowLayer();
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(px * 0.14f);
        stroke.setColor(luma(o.color) > 0.5f ? 0xFF000000 : 0xFFFFFFFF);

        String txt = o.text == null || o.text.isEmpty() ? " " : o.text;
        int maxW = Math.max(40, (int) (dispW * 0.92f));
        StaticLayout probe = StaticLayout.Builder.obtain(txt, 0, txt.length(), fill, maxW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).build();
        float widest = 1;
        for (int i = 0; i < probe.getLineCount(); i++) {
            widest = Math.max(widest, probe.getLineWidth(i));
        }
        int lw = (int) Math.ceil(widest) + 2;
        StaticLayout fl = StaticLayout.Builder.obtain(txt, 0, txt.length(), fill, lw)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).build();
        StaticLayout sl = StaticLayout.Builder.obtain(txt, 0, txt.length(), stroke, lw)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).build();
        int pad = (int) Math.ceil(o.box ? px * 0.4f : px * 0.2f);
        int bw = lw + 2 * pad, bh = fl.getHeight() + 2 * pad;
        Bitmap bm = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        if (o.box) {
            Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
            bp.setColor(luma(o.color) > 0.5f ? 0xB3000000 : 0xB3FFFFFF);
            c.drawRoundRect(new RectF(0, 0, bw, bh), px * 0.3f, px * 0.3f, bp);
        }
        c.translate(pad, pad);
        if (o.outline && !o.box) {
            sl.draw(c);
        }
        fl.draw(c);
        int rot = ((360 - rotationDeg) % 360 + 360) % 360;
        if (rot != 0) {
            Matrix m = new Matrix();
            m.postRotate(rot);
            Bitmap r = Bitmap.createBitmap(bm, 0, 0, bw, bh, m, true);
            bm.recycle();
            return r;
        }
        return bm;
    }

    static float luma(int c) {
        return (0.299f * ((c >> 16) & 255) + 0.587f * ((c >> 8) & 255) + 0.114f * (c & 255)) / 255f;
    }

    // ------------------------------------------------------------------ anteprima (ColorMatrix)

    private static float[] lerpM(float[] m, float k) {
        float[] id = {1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0};
        float[] r = new float[20];
        for (int i = 0; i < 20; i++) {
            r[i] = id[i] * (1 - k) + m[i] * k;
        }
        return r;
    }

    /** Stessa catena di colore dello shader dell'esportazione, come ColorMatrix per l'anteprima. */
    static android.graphics.ColorMatrix colorMatrix(float[] u) {
        android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
        if (u[U_GRAY] > 0) {
            cm.postConcat(new android.graphics.ColorMatrix(lerpM(new float[]{
                    .299f, .587f, .114f, 0, 0, .299f, .587f, .114f, 0, 0, .299f, .587f, .114f, 0, 0, 0, 0, 0, 1, 0},
                    u[U_GRAY])));
        }
        if (u[U_SEPIA] > 0) {
            cm.postConcat(new android.graphics.ColorMatrix(lerpM(new float[]{
                    .393f, .769f, .189f, 0, 0, .349f, .686f, .168f, 0, 0, .272f, .534f, .131f, 0, 0, 0, 0, 0, 1, 0},
                    u[U_SEPIA])));
        }
        if (u[U_INV] > 0) {
            cm.postConcat(new android.graphics.ColorMatrix(lerpM(new float[]{
                    -1, 0, 0, 0, 255, 0, -1, 0, 0, 255, 0, 0, -1, 0, 255, 0, 0, 0, 1, 0}, u[U_INV])));
        }
        if (u[U_COOL] > 0) {
            cm.postConcat(new android.graphics.ColorMatrix(lerpM(new float[]{
                    .9f, 0, 0, 0, -5.1f, 0, .97f, 0, 0, 0, 0, 0, 1.12f, 0, 10.2f, 0, 0, 0, 1, 0}, u[U_COOL])));
        }
        if (u[U_WARM] > 0) {
            cm.postConcat(new android.graphics.ColorMatrix(lerpM(new float[]{
                    1.12f, 0, 0, 0, 7.65f, 0, 1f, 0, 0, 2.55f, 0, 0, .88f, 0, -7.65f, 0, 0, 0, 1, 0}, u[U_WARM])));
        }
        if (u[U_SAT] != 1) {
            android.graphics.ColorMatrix sm = new android.graphics.ColorMatrix();
            sm.setSaturation(u[U_SAT]);
            cm.postConcat(sm);
        }
        float c = u[U_CON];
        float f = u[U_FADE];
        float off = 127.5f * (1 - c);
        float lf = 1f - 0.07f * u[U_CAM];
        float lo = 255f * 0.07f * u[U_CAM];
        cm.postConcat(new android.graphics.ColorMatrix(new float[]{
                c * f * lf, 0, 0, 0, off * f * lf + lo, 0, c * f * lf, 0, 0, off * f * lf + lo * 0.95f,
                0, 0, c * f * lf, 0, off * f * lf + lo * 0.85f, 0, 0, 0, 1, 0}));
        return cm;
    }

    /** Zoom al progresso p (0..1) tra a e b, con curva lineare o morbida. */
    static float zoomAt(float a, float b, boolean soft, double p) {
        float e = (float) Math.max(0, Math.min(1, p));
        if (soft) {
            e = e * e * (3 - 2 * e);
        }
        return a + (b - a) * e;
    }

    static boolean needsGrab(float[] u) {
        return u[U_PIX] > 0 || u[U_BLUR] > 0 || u[U_SPLIT] > 0 || (u[U_CRT] > 0 && u[U_WARP] > 0) || u[U_VHS] > 0 || u[U_FISH] > 0;
    }

    static boolean isNeutral(float[] u) {
        return u[U_GRAY] == 0 && u[U_SEPIA] == 0 && u[U_INV] == 0 && u[U_VIG] == 0 && u[U_BLUR] == 0
                && u[U_PIX] == 0 && u[U_SAT] == 1 && u[U_CON] == 1 && u[U_FADE] == 1 && u[U_SPLIT] == 0
                && u[U_ZOOM] == 1 && u[U_CRT] == 0 && u[U_VHS] == 0 && u[U_FISH] == 0 && u[U_COOL] == 0
                && u[U_CAM] == 0 && u[U_WARM] == 0 && u[U_MIRH] == 0 && u[U_MIRV] == 0;
    }
}
