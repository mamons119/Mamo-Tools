package it.mamotools;

import android.app.Activity;
import android.app.Dialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * Immagini Editor: ritaglio con le funzioni standard (rapporti, rotazione, specchio, raddrizza, zoom) e maschera
 * di appoggio per centrare l'immagine come si preferisce. La maschera si puo' salvare, esportare e importare.
 */
public class ImageEditorActivity extends Activity {
    private static final int REQ_PICK = 61, REQ_IMPORT = 62, REQ_EXPORT = 63;
    private static final int MAX_SIDE = 4096;
    private static final int MATCH = Ui.MATCH, WRAP = Ui.WRAP;

    private ImageEditView view;
    private Uri pickedUri;
    private String pickedName = "immagine";
    private boolean pickedPng;

    private LinearLayout startBox, editorBox, body, cropPanel, maskPanel;
    private ScrollView panelScroll;
    private Button saveBtn;
    private TextView infoText, hintText, fineText, tabCrop, tabMask;
    private SeekBar fineBar;
    private TextView[] ratioChips, toolChips;
    private TextView styleChip, eyeChip;
    private Button undoBtn, delBtn, clearBtn;
    private boolean updating;
    private int tab;
    private ImageMask pendingExport;

    private static final String[] RATIO_NAMES = {"Libero", "Originale", "1:1", "4:3", "3:4", "3:2", "2:3", "16:9",
            "9:16", "Altro…"};
    private static final float[] RATIO_VALUES = {0f, -1f, 1f, 4f / 3f, 3f / 4f, 3f / 2f, 2f / 3f, 16f / 9f,
            9f / 16f, -2f};
    private static final String[] TOOL_NAMES = {"✋ Immagine", "▭ Rettangolo", "◯ Ellisse", "✎ Libero", "☝ Seleziona"};
    private static final String[] STYLE_NAMES = {"Contorno", "Riempita", "Oscura fuori"};
    private static final String[] HINTS = {
            "Trascina per spostare l'immagine, pizzica per ingrandire. Trascina i bordi della cornice per ritagliare.",
            "Trascina sull'immagine per disegnare un rettangolo. Con due dita sposti e ingrandisci l'immagine.",
            "Trascina sull'immagine per disegnare un'ellisse. Con due dita sposti e ingrandisci l'immagine.",
            "Disegna con il dito il contorno della forma. Con due dita sposti e ingrandisci l'immagine.",
            "Tocca una forma per selezionarla: trascinala per spostarla, usa gli angoli per ridimensionarla."};

    private int dp(int v) {
        return Ui.dp(this, v);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        // ---- intestazione
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(34), dp(16), dp(8));
        header.addView(Ui.text(this, "Immagini Editor", 24, Ui.TEXT, true), new LinearLayout.LayoutParams(0, WRAP, 1f));
        Button info = Ui.btn(this, "i", Ui.CARD2, Ui.ACCENT, v -> Ui.infoDialog(this, "Immagini Editor",
                "RITAGLIO\nTrascina l'immagine e pizzica per ingrandire. Trascina i bordi o gli angoli della cornice "
                        + "per ritagliare; scegli un rapporto (1:1, 4:3, 16:9...) oppure \"Libero\". Ruota di 90°, specchia "
                        + "e raddrizza con il cursore.\n\nMASCHERA\nDisegna un rettangolo, un'ellisse o una forma libera: "
                        + "e' solo una guida, resta ferma sulla cornice mentre sposti, ingrandisci e ritagli l'immagine "
                        + "per centrare cio' che ti interessa. Non viene salvata nell'immagine. Puoi salvarla, esportarla "
                        + "e importarla per usarla con altre immagini: si adatta alla cornice senza deformarsi.\n\n"
                        + "Le immagini molto grandi sono ridotte a " + MAX_SIDE + " pixel sul lato lungo."));
        info.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.SERIF,
                android.graphics.Typeface.BOLD_ITALIC));
        info.setTextSize(16);
        header.addView(info, new LinearLayout.LayoutParams(dp(38), dp(38)));
        saveBtn = Ui.btn(this, "Salva", Ui.ACCENT, Color.BLACK, v -> saveDialog());
        saveBtn.setEnabled(false);
        saveBtn.setAlpha(0.4f);
        header.addView(saveBtn, Ui.lp(this, dp(84), dp(38), 8, 0));
        root.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));

        // ---- schermata iniziale
        startBox = new LinearLayout(this);
        startBox.setOrientation(LinearLayout.VERTICAL);
        startBox.setPadding(dp(16), dp(8), dp(16), dp(16));
        startBox.addView(Ui.text(this, "Ritaglia e inquadra le tue immagini.", 14, Ui.DIM, false),
                Ui.lp(this, MATCH, WRAP, 0, 0));
        Ui.PickCard pc = new Ui.PickCard(this, "✂", "Scegli un'immagine", "Dalla Galleria o dai file", v -> pick());
        startBox.addView(pc.view, Ui.lp(this, MATCH, WRAP, 0, 14));
        LinearLayout f = Ui.card(this);
        f.addView(Ui.section(this, "Cosa puoi fare"));
        f.addView(Ui.text(this, "•  Ritagliare con rapporti standard o libero\n•  Ruotare, specchiare e raddrizzare\n"
                + "•  Disegnare una maschera (rettangolo, ellisse, forma libera) per centrare l'immagine come vuoi\n"
                + "•  Salvare e importare le maschere per riusarle su altre immagini\n"
                + "•  Salvare in JPG, PNG o WEBP", 14, Ui.TEXT, false));
        startBox.addView(f, Ui.lp(this, MATCH, WRAP, 0, 12));
        root.addView(startBox, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        // ---- editor
        editorBox = new LinearLayout(this);
        editorBox.setOrientation(LinearLayout.VERTICAL);
        editorBox.setVisibility(View.GONE);
        body = new LinearLayout(this);
        view = new ImageEditView(this);
        view.setOnChange(this::refresh);
        body.addView(view);
        panelScroll = new ScrollView(this);
        panelScroll.setBackgroundColor(Ui.CARD);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(12), dp(14), dp(14));
        panelScroll.addView(panel, new ViewGroup.LayoutParams(MATCH, WRAP));
        body.addView(panelScroll);
        editorBox.addView(body, new LinearLayout.LayoutParams(MATCH, MATCH));
        root.addView(editorBox, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        // schede
        LinearLayout tabs = new LinearLayout(this);
        tabCrop = Ui.chip(this, "✂  Ritaglia");
        tabMask = Ui.chip(this, "◫  Maschera");
        tabCrop.setOnClickListener(v -> selectTab(0));
        tabMask.setOnClickListener(v -> selectTab(1));
        tabs.addView(tabCrop, new LinearLayout.LayoutParams(0, dp(42), 1f));
        tabs.addView(tabMask, Ui.lp(this, 0, dp(42), 8, 0, 1f));
        panel.addView(tabs, new LinearLayout.LayoutParams(MATCH, WRAP));
        infoText = Ui.text(this, "", 12, Ui.DIM, false);
        infoText.setGravity(Gravity.CENTER);
        panel.addView(infoText, Ui.lp(this, MATCH, WRAP, 0, 8));

        buildCropPanel();
        buildMaskPanel();
        panel.addView(cropPanel, Ui.lp(this, MATCH, WRAP, 0, 6));
        panel.addView(maskPanel, Ui.lp(this, MATCH, WRAP, 0, 6));

        setContentView(root);
        applyLayout();
        selectTab(0);
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        applyLayout();
    }

    private void applyLayout() {
        boolean land = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        body.setOrientation(land ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        int hp = getResources().getDisplayMetrics().heightPixels;
        if (land) {
            view.setLayoutParams(new LinearLayout.LayoutParams(0, MATCH, 1f));
            panelScroll.setLayoutParams(new LinearLayout.LayoutParams(dp(340), MATCH));
        } else {
            view.setLayoutParams(new LinearLayout.LayoutParams(MATCH, 0, 1f));
            panelScroll.setLayoutParams(new LinearLayout.LayoutParams(MATCH, (int) (hp * 0.40f)));
        }
    }

    // ------------------------------------------------------------------ pannelli

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private Button actionBtn(String label, View.OnClickListener l) {
        Button b = Ui.btn(this, label, Ui.CARD2, Ui.TEXT, l);
        b.setTextSize(12);
        b.setPadding(dp(4), 0, dp(4), 0);
        return b;
    }

    private void buildCropPanel() {
        cropPanel = new LinearLayout(this);
        cropPanel.setOrientation(LinearLayout.VERTICAL);
        cropPanel.addView(Ui.text(this, "Rapporto della cornice", 12, Ui.DIM, false));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout rr = new LinearLayout(this);
        hs.addView(rr);
        ratioChips = new TextView[RATIO_NAMES.length];
        for (int i = 0; i < RATIO_NAMES.length; i++) {
            final int idx = i;
            ratioChips[i] = Ui.chip(this, RATIO_NAMES[i]);
            ratioChips[i].setTextSize(13);
            ratioChips[i].setPadding(dp(14), 0, dp(14), 0);
            ratioChips[i].setOnClickListener(v -> chooseRatio(idx));
            rr.addView(ratioChips[i], Ui.lp(this, WRAP, dp(40), i == 0 ? 0 : 6, 0));
        }
        cropPanel.addView(hs, Ui.lp(this, MATCH, WRAP, 0, 6));

        LinearLayout r1 = row();
        r1.addView(actionBtn("⟲  Sinistra", v -> view.rotate90(-1)), new LinearLayout.LayoutParams(0, dp(42), 1f));
        r1.addView(actionBtn("⟳  Destra", v -> view.rotate90(1)), Ui.lp(this, 0, dp(42), 6, 0, 1f));
        r1.addView(actionBtn("⇋  Specchia", v -> view.flip(true)), Ui.lp(this, 0, dp(42), 6, 0, 1f));
        r1.addView(actionBtn("⇅  Capovolgi", v -> view.flip(false)), Ui.lp(this, 0, dp(42), 6, 0, 1f));
        cropPanel.addView(r1, Ui.lp(this, MATCH, WRAP, 0, 10));

        fineText = Ui.text(this, "", 13, Ui.TEXT, false);
        cropPanel.addView(fineText, Ui.lp(this, MATCH, WRAP, 0, 12));
        fineBar = Ui.seek(this, new Ui.SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) {
                    view.setFine((p - 450) / 10f);
                }
            }
        });
        fineBar.setMax(900);
        fineBar.setProgress(450);
        cropPanel.addView(fineBar, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout r2 = row();
        r2.addView(actionBtn("Azzera raddrizzamento", v -> view.setFine(0)), new LinearLayout.LayoutParams(0, dp(40), 1f));
        r2.addView(actionBtn("↺  Ripristina tutto", v -> view.resetTransform()), Ui.lp(this, 0, dp(40), 6, 0, 1f));
        cropPanel.addView(r2, Ui.lp(this, MATCH, WRAP, 0, 8));
    }

    private void buildMaskPanel() {
        maskPanel = new LinearLayout(this);
        maskPanel.setOrientation(LinearLayout.VERTICAL);
        maskPanel.addView(Ui.text(this, "Strumento", 12, Ui.DIM, false));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout tr = new LinearLayout(this);
        hs.addView(tr);
        toolChips = new TextView[TOOL_NAMES.length];
        for (int i = 0; i < TOOL_NAMES.length; i++) {
            final int idx = i;
            toolChips[i] = Ui.chip(this, TOOL_NAMES[i]);
            toolChips[i].setTextSize(13);
            toolChips[i].setPadding(dp(14), 0, dp(14), 0);
            toolChips[i].setOnClickListener(v -> view.setMode(idx));
            tr.addView(toolChips[i], Ui.lp(this, WRAP, dp(40), i == 0 ? 0 : 6, 0));
        }
        maskPanel.addView(hs, Ui.lp(this, MATCH, WRAP, 0, 6));
        hintText = Ui.text(this, "", 12, Ui.DIM, false);
        maskPanel.addView(hintText, Ui.lp(this, MATCH, WRAP, 0, 8));

        LinearLayout r1 = row();
        undoBtn = actionBtn("↶  Annulla", v -> view.undoMask());
        delBtn = actionBtn("🗑  Elimina forma", v -> view.deleteSelected());
        clearBtn = actionBtn("Cancella tutto", v -> view.clearMask());
        r1.addView(undoBtn, new LinearLayout.LayoutParams(0, dp(42), 1f));
        r1.addView(delBtn, Ui.lp(this, 0, dp(42), 6, 0, 1.2f));
        r1.addView(clearBtn, Ui.lp(this, 0, dp(42), 6, 0, 1f));
        maskPanel.addView(r1, Ui.lp(this, MATCH, WRAP, 0, 10));

        LinearLayout r2 = row();
        eyeChip = Ui.chip(this, "");
        eyeChip.setTextSize(13);
        eyeChip.setOnClickListener(v -> view.setMaskVisible(!view.isMaskVisible()));
        styleChip = Ui.chip(this, "");
        styleChip.setTextSize(13);
        styleChip.setOnClickListener(v -> view.setMaskStyle((view.getMaskStyle() + 1) % STYLE_NAMES.length));
        r2.addView(eyeChip, new LinearLayout.LayoutParams(0, dp(42), 1f));
        r2.addView(styleChip, Ui.lp(this, 0, dp(42), 6, 0, 1.2f));
        maskPanel.addView(r2, Ui.lp(this, MATCH, WRAP, 0, 8));

        maskPanel.addView(Ui.text(this, "Maschere", 12, Ui.DIM, false), Ui.lp(this, MATCH, WRAP, 0, 14));
        LinearLayout r3 = row();
        r3.addView(actionBtn("💾  Salva", v -> saveMaskDialog()), new LinearLayout.LayoutParams(0, dp(42), 1f));
        r3.addView(actionBtn("📂  Carica", v -> libraryDialog()), Ui.lp(this, 0, dp(42), 6, 0, 1f));
        r3.addView(actionBtn("⇪  Esporta", v -> exportMask()), Ui.lp(this, 0, dp(42), 6, 0, 1f));
        maskPanel.addView(r3, Ui.lp(this, MATCH, WRAP, 0, 6));
    }

    private void selectTab(int t) {
        tab = t;
        cropPanel.setVisibility(t == 0 ? View.VISIBLE : View.GONE);
        maskPanel.setVisibility(t == 1 ? View.VISIBLE : View.GONE);
        if (t == 0 && view != null) {
            view.setMode(ImageEditView.MODE_IMAGE);
        }
        refresh();
    }

    private void chooseRatio(int idx) {
        float v = RATIO_VALUES[idx];
        if (v == -2f) {
            customRatioDialog();
        } else if (v == -1f) {
            view.setRatio(0f, true);
        } else {
            view.setRatio(v, false);
        }
    }

    private void refresh() {
        if (view == null || ratioChips == null || toolChips == null) {
            return;
        }
        updating = true;
        Ui.styleChip(this, tabCrop, tab == 0);
        Ui.styleChip(this, tabMask, tab == 1);
        // rapporti
        int sel = -1;
        if (view.getRatio() <= 0f && !view.isRatioOriginal()) {
            sel = 0;
        } else if (view.isRatioOriginal()) {
            sel = 1;
        } else {
            for (int i = 2; i < RATIO_VALUES.length - 1; i++) {
                if (Math.abs(RATIO_VALUES[i] - view.getRatio()) < 0.001f) {
                    sel = i;
                }
            }
            if (sel < 0) {
                sel = RATIO_VALUES.length - 1;
            }
        }
        for (int i = 0; i < ratioChips.length; i++) {
            Ui.styleChip(this, ratioChips[i], i == sel);
        }
        float fine = view.getFine();
        fineText.setText(String.format(Locale.US, "Raddrizza: %+.1f°", fine));
        fineBar.setProgress(Math.round(fine * 10) + 450);
        int[] o = view.outputSize();
        infoText.setText("Ritaglio: " + o[0] + " × " + o[1] + " px");
        // maschera
        int m = view.getMode();
        for (int i = 0; i < toolChips.length; i++) {
            Ui.styleChip(this, toolChips[i], i == m);
        }
        hintText.setText(HINTS[m]);
        undoBtn.setEnabled(view.canUndo());
        undoBtn.setAlpha(view.canUndo() ? 1f : 0.4f);
        delBtn.setEnabled(view.hasSelection());
        delBtn.setAlpha(view.hasSelection() ? 1f : 0.4f);
        clearBtn.setEnabled(view.shapeCount() > 0);
        clearBtn.setAlpha(view.shapeCount() > 0 ? 1f : 0.4f);
        eyeChip.setText(view.isMaskVisible() ? "👁  Maschera visibile" : "🚫  Maschera nascosta");
        Ui.styleChip(this, eyeChip, view.isMaskVisible());
        styleChip.setText("Stile: " + STYLE_NAMES[view.getMaskStyle()]);
        Ui.styleChip(this, styleChip, false);
        updating = false;
    }

    // ------------------------------------------------------------------ scelta e caricamento

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(i, REQ_PICK);
        } catch (Exception e) {
            Toast.makeText(this, "Impossibile aprire il selettore di file.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri u = data.getData();
        if (req == REQ_PICK) {
            load(u);
        } else if (req == REQ_IMPORT) {
            importMask(u);
        } else if (req == REQ_EXPORT && pendingExport != null) {
            try (OutputStream os = getContentResolver().openOutputStream(u)) {
                if (os == null) {
                    throw new IOException("file non scrivibile");
                }
                os.write(pendingExport.toJson().toString(2).getBytes(StandardCharsets.UTF_8));
                Toast.makeText(this, "Maschera esportata.", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Ui.infoDialog(this, "Esportazione non riuscita", String.valueOf(e.getMessage()));
            }
            pendingExport = null;
        }
    }

    private void load(final Uri uri) {
        final Dialog wait = waitDialog("Apro l'immagine...");
        new Thread(() -> {
            Bitmap b = null;
            String err = null;
            try {
                b = decode(uri);
            } catch (Throwable t) {
                err = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            }
            final Bitmap fb = b;
            final String fe = err;
            runOnUiThread(() -> {
                try {
                    wait.dismiss();
                } catch (Exception ignored) {
                }
                if (isFinishing()) {
                    return;
                }
                if (fb == null) {
                    Ui.infoDialog(this, "Immagine non leggibile", "Questa immagine non sembra leggibile dal telefono."
                            + (fe != null ? "\n\n" + fe : ""));
                    return;
                }
                pickedUri = uri;
                pickedName = queryName(uri);
                String mime = getContentResolver().getType(uri);
                pickedPng = mime != null && (mime.contains("png") || mime.contains("webp") || mime.contains("gif"));
                startBox.setVisibility(View.GONE);
                editorBox.setVisibility(View.VISIBLE);
                saveBtn.setEnabled(true);
                saveBtn.setAlpha(1f);
                view.setBitmap(fb);
                selectTab(0);
            });
        }).start();
    }

    private Bitmap decode(Uri uri) throws IOException {
        ImageDecoder.Source src = ImageDecoder.createSource(getContentResolver(), uri);
        return ImageDecoder.decodeBitmap(src, (d, info, s) -> {
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
            int big = Math.max(w, h);
            if (big > MAX_SIDE) {
                d.setTargetSize(Math.max(1, w * MAX_SIDE / big), Math.max(1, h * MAX_SIDE / big));
            }
        });
    }

    private String queryName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) {
                    return n;
                }
            }
        } catch (Exception ignored) {
        }
        String p = uri.getLastPathSegment();
        return p == null ? "immagine" : p;
    }

    // ------------------------------------------------------------------ finestre

    private Dialog newDialog(LinearLayout box, float widthFrac) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        box.setBackground(Ui.round(this, Ui.CARD, 20));
        box.setPadding(dp(20), dp(20), dp(20), dp(16));
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            w.setDimAmount(0.6f);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * widthFrac), WRAP);
            w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        return d;
    }

    private Dialog waitDialog(String msg) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        Ui.Loading ld = new Ui.Loading(this, msg);
        box.addView(ld, new LinearLayout.LayoutParams(MATCH, WRAP));
        Dialog d = newDialog(box, 0.78f);
        d.setCancelable(false);
        d.show();
        return d;
    }

    private void customRatioDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.text(this, "Rapporto personalizzato", 18, Ui.TEXT, true));
        box.addView(Ui.text(this, "Larghezza : altezza", 13, Ui.DIM, false), Ui.lp(this, MATCH, WRAP, 0, 4));
        LinearLayout r = row();
        final EditText a = numberField("5");
        final EditText b = numberField("4");
        r.addView(a, new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView colon = Ui.text(this, ":", 22, Ui.TEXT, true);
        colon.setGravity(Gravity.CENTER);
        r.addView(colon, new LinearLayout.LayoutParams(dp(30), WRAP));
        r.addView(b, new LinearLayout.LayoutParams(0, WRAP, 1f));
        box.addView(r, Ui.lp(this, MATCH, WRAP, 0, 14));
        final Dialog d = newDialog(box, 0.86f);
        LinearLayout br = row();
        br.addView(Ui.btn(this, "Annulla", Ui.CARD2, Ui.TEXT, v -> d.dismiss()), new LinearLayout.LayoutParams(0, dp(46), 1f));
        br.addView(Ui.btn(this, "Applica", Ui.ACCENT, Color.BLACK, v -> {
            try {
                float w = Float.parseFloat(a.getText().toString().trim().replace(',', '.'));
                float h = Float.parseFloat(b.getText().toString().trim().replace(',', '.'));
                if (w > 0 && h > 0 && w / h > 0.1f && w / h < 10f) {
                    d.dismiss();
                    view.setRatio(w / h, false);
                    return;
                }
            } catch (Exception ignored) {
            }
            Toast.makeText(this, "Inserisci due numeri validi.", Toast.LENGTH_SHORT).show();
        }), Ui.lp(this, 0, dp(46), 8, 0, 1f));
        box.addView(br, Ui.lp(this, MATCH, WRAP, 0, 16));
        d.show();
    }

    private EditText numberField(String init) {
        EditText e = new EditText(this);
        e.setText(init);
        e.setGravity(Gravity.CENTER);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        e.setTextColor(Ui.TEXT);
        e.setBackground(Ui.round(this, Ui.CARD2, 12));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        return e;
    }

    // ------------------------------------------------------------------ maschere

    private void saveMaskDialog() {
        if (view.shapeCount() == 0) {
            Toast.makeText(this, "Disegna prima almeno una forma.", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.text(this, "Salva maschera", 18, Ui.TEXT, true));
        box.addView(Ui.text(this, "Resta nell'app e la ritrovi in \"Carica\".", 13, Ui.DIM, false),
                Ui.lp(this, MATCH, WRAP, 0, 4));
        final EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("Nome della maschera");
        name.setText("Maschera " + (ImageMask.saved(this).size() + 1));
        name.setSelectAllOnFocus(true);
        name.setTextColor(Ui.TEXT);
        name.setHintTextColor(Ui.DIM);
        name.setBackground(Ui.round(this, Ui.CARD2, 12));
        name.setPadding(dp(14), dp(10), dp(14), dp(10));
        box.addView(name, Ui.lp(this, MATCH, WRAP, 0, 14));
        final Dialog d = newDialog(box, 0.88f);
        LinearLayout br = row();
        br.addView(Ui.btn(this, "Annulla", Ui.CARD2, Ui.TEXT, v -> d.dismiss()), new LinearLayout.LayoutParams(0, dp(46), 1f));
        br.addView(Ui.btn(this, "Salva", Ui.ACCENT, Color.BLACK, v -> {
            String n = name.getText().toString().trim();
            if (n.isEmpty()) {
                n = "Maschera";
            }
            try {
                ImageMask.save(this, view.getMask(), n);
                d.dismiss();
                Toast.makeText(this, "Maschera salvata.", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Ui.infoDialog(this, "Salvataggio non riuscito", String.valueOf(e.getMessage()));
            }
        }), Ui.lp(this, 0, dp(46), 8, 0, 1.3f));
        box.addView(br, Ui.lp(this, MATCH, WRAP, 0, 16));
        d.show();
    }

    private void libraryDialog() {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.text(this, "Maschere salvate", 18, Ui.TEXT, true));
        final Dialog d = newDialog(box, 0.92f);
        ScrollView sv = new ScrollView(this);
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list, new ViewGroup.LayoutParams(MATCH, WRAP));
        box.addView(sv, new LinearLayout.LayoutParams(MATCH, WRAP));
        fillLibrary(list, d);
        LinearLayout br = row();
        br.addView(Ui.btn(this, "Importa da file…", Ui.CARD2, Ui.ACCENT, v -> {
            d.dismiss();
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            try {
                startActivityForResult(i, REQ_IMPORT);
            } catch (Exception e) {
                Toast.makeText(this, "Impossibile aprire il selettore di file.", Toast.LENGTH_LONG).show();
            }
        }), new LinearLayout.LayoutParams(0, dp(46), 1.3f));
        br.addView(Ui.btn(this, "Chiudi", Ui.CARD2, Ui.TEXT, v -> d.dismiss()), Ui.lp(this, 0, dp(46), 8, 0, 1f));
        box.addView(br, Ui.lp(this, MATCH, WRAP, 0, 14));
        d.show();
    }

    private void fillLibrary(final LinearLayout list, final Dialog d) {
        list.removeAllViews();
        List<File> files = ImageMask.saved(this);
        if (files.isEmpty()) {
            TextView t = Ui.text(this, "Nessuna maschera salvata. Disegnane una e tocca \"Salva\", oppure importa un file.",
                    13, Ui.DIM, false);
            t.setPadding(0, dp(12), 0, dp(4));
            list.addView(t);
            return;
        }
        for (final File f : files) {
            final ImageMask m;
            try {
                m = ImageMask.read(f);
            } catch (Exception e) {
                continue;
            }
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(12), dp(10), dp(6), dp(10));
            r.setBackground(Ui.round(this, Ui.CARD2, 12));
            r.setClickable(true);
            r.setOnClickListener(v -> {
                d.dismiss();
                view.setMask(m);
                view.setMode(ImageEditView.MODE_IMAGE);
                Toast.makeText(this, "Maschera caricata.", Toast.LENGTH_SHORT).show();
            });
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView n = Ui.text(this, m.name.isEmpty() ? "Maschera" : m.name, 15, Ui.TEXT, true);
            n.setSingleLine(true);
            n.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(n);
            col.addView(Ui.text(this, m.summary(), 11, Ui.DIM, false));
            r.addView(col, new LinearLayout.LayoutParams(0, WRAP, 1f));
            TextView del = Ui.text(this, "🗑", 18, Ui.DANGER, false);
            del.setGravity(Gravity.CENTER);
            del.setOnClickListener(v -> {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                fillLibrary(list, d);
            });
            r.addView(del, new LinearLayout.LayoutParams(dp(44), dp(40)));
            list.addView(r, Ui.lp(this, MATCH, WRAP, 0, 8));
        }
    }

    private void exportMask() {
        if (view.shapeCount() == 0) {
            Toast.makeText(this, "Disegna prima almeno una forma.", Toast.LENGTH_SHORT).show();
            return;
        }
        pendingExport = view.getMask();
        if (pendingExport.name.isEmpty()) {
            pendingExport.name = "Maschera";
        }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        i.putExtra(Intent.EXTRA_TITLE, "maschera.mamask.json");
        try {
            startActivityForResult(i, REQ_EXPORT);
        } catch (Exception e) {
            Toast.makeText(this, "Impossibile aprire il selettore di file.", Toast.LENGTH_LONG).show();
        }
    }

    private void importMask(Uri u) {
        try (InputStream in = getContentResolver().openInputStream(u)) {
            if (in == null) {
                throw new IOException("file non leggibile");
            }
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > 2_000_000) {
                    throw new IOException("file troppo grande");
                }
            }
            ImageMask m = ImageMask.fromJson(new String(bo.toByteArray(), StandardCharsets.UTF_8));
            if (m.name.isEmpty()) {
                m.name = queryName(u).replace(".mamask.json", "").replace(".json", "");
            }
            ImageMask.save(this, m, m.name);      // finisce anche nell'elenco delle maschere salvate
            view.setMask(m);
            view.setMode(ImageEditView.MODE_IMAGE);
            selectTab(1);
            Toast.makeText(this, "Maschera importata.", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Ui.infoDialog(this, "Importazione non riuscita", "Il file non sembra una maschera di Mamo Tools.");
        }
    }

    // ------------------------------------------------------------------ salvataggio

    private void saveDialog() {
        if (!view.hasImage()) {
            return;
        }
        final int[] fmt = {pickedPng ? 1 : 0};
        final int[] quality = {92};
        final int[] maxSide = {0};
        final int[] sizes = {0, 4096, 2048, 1080};
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.text(this, "Salva immagine", 18, Ui.TEXT, true));
        box.addView(Ui.text(this, "Formato", 12, Ui.DIM, false), Ui.lp(this, MATCH, WRAP, 0, 12));
        final TextView[] fc = new TextView[3];
        final TextView[] sc = new TextView[sizes.length];
        final TextView qText = Ui.text(this, "", 13, Ui.TEXT, false);
        final SeekBar qBar = Ui.seek(this, new Ui.SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                quality[0] = p + 1;
                qText.setText("Qualità: " + quality[0] + "%");
            }
        });
        final TextView outText = Ui.text(this, "", 13, Ui.ACCENT, true);
        final Runnable upd = () -> {
            for (int i = 0; i < fc.length; i++) {
                Ui.styleChip(this, fc[i], i == fmt[0]);
            }
            for (int i = 0; i < sc.length; i++) {
                Ui.styleChip(this, sc[i], sizes[i] == maxSide[0]);
            }
            boolean q = fmt[0] != 1;
            qText.setVisibility(q ? View.VISIBLE : View.GONE);
            qBar.setVisibility(q ? View.VISIBLE : View.GONE);
            int[] o = view.outputSize();
            int w = o[0], h = o[1];
            if (maxSide[0] > 0 && Math.max(w, h) > maxSide[0]) {
                float k = maxSide[0] / (float) Math.max(w, h);
                w = Math.round(w * k);
                h = Math.round(h * k);
            }
            outText.setText("Risultato: " + w + " × " + h + " px");
        };
        String[] fn = {"JPG", "PNG", "WEBP"};
        LinearLayout fr = row();
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            fc[i] = Ui.chip(this, fn[i]);
            fc[i].setOnClickListener(v -> {
                fmt[0] = idx;
                upd.run();
            });
            fr.addView(fc[i], Ui.lp(this, 0, dp(42), i == 0 ? 0 : 6, 0, 1f));
        }
        box.addView(fr, Ui.lp(this, MATCH, WRAP, 0, 6));
        box.addView(qText, Ui.lp(this, MATCH, WRAP, 0, 14));
        qBar.setMax(99);
        qBar.setProgress(91);
        box.addView(qBar, new LinearLayout.LayoutParams(MATCH, WRAP));
        box.addView(Ui.text(this, "Lato massimo", 12, Ui.DIM, false), Ui.lp(this, MATCH, WRAP, 0, 12));
        LinearLayout sr = row();
        String[] sn = {"Originale", "4096", "2048", "1080"};
        for (int i = 0; i < sizes.length; i++) {
            final int idx = i;
            sc[i] = Ui.chip(this, sn[i]);
            sc[i].setTextSize(13);
            sc[i].setOnClickListener(v -> {
                maxSide[0] = sizes[idx];
                upd.run();
            });
            sr.addView(sc[i], Ui.lp(this, 0, dp(40), i == 0 ? 0 : 6, 0, 1f));
        }
        box.addView(sr, Ui.lp(this, MATCH, WRAP, 0, 6));
        box.addView(outText, Ui.lp(this, MATCH, WRAP, 0, 14));
        box.addView(Ui.text(this, "La maschera non viene salvata nell'immagine.", 11, Ui.DIM, false),
                Ui.lp(this, MATCH, WRAP, 0, 4));
        final Dialog d = newDialog(box, 0.92f);
        LinearLayout br = row();
        br.addView(Ui.btn(this, "Annulla", Ui.CARD2, Ui.TEXT, v -> d.dismiss()), new LinearLayout.LayoutParams(0, dp(46), 1f));
        br.addView(Ui.btn(this, "Salva", Ui.ACCENT, Color.BLACK, v -> {
            d.dismiss();
            doSave(fmt[0], quality[0], maxSide[0]);
        }), Ui.lp(this, 0, dp(46), 8, 0, 1.3f));
        box.addView(br, Ui.lp(this, MATCH, WRAP, 0, 16));
        upd.run();
        d.show();
    }

    private void doSave(final int fmt, final int quality, final int maxSide) {
        final Dialog wait = waitDialog("Salvo l'immagine...");
        new Thread(() -> {
            Uri out = null;
            String err = null;
            int ow = 0, oh = 0;
            try {
                Bitmap bm = view.render(maxSide);
                ow = bm.getWidth();
                oh = bm.getHeight();
                if (fmt == 0) {
                    Bitmap flat = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(flat);
                    c.drawColor(Color.WHITE);
                    c.drawBitmap(bm, 0, 0, null);
                    bm.recycle();
                    bm = flat;
                }
                final Bitmap fb = bm;
                String base = baseName(pickedName);
                String ext = fmt == 0 ? ".jpg" : fmt == 1 ? ".png" : ".webp";
                String mime = fmt == 0 ? "image/jpeg" : fmt == 1 ? "image/png" : "image/webp";
                Bitmap.CompressFormat cf = fmt == 0 ? Bitmap.CompressFormat.JPEG
                        : fmt == 1 ? Bitmap.CompressFormat.PNG
                        : (android.os.Build.VERSION.SDK_INT >= 30 ? Bitmap.CompressFormat.WEBP_LOSSY
                        : Bitmap.CompressFormat.WEBP);
                out = saveImage(base + ext, mime, os -> {
                    if (!fb.compress(cf, quality, os)) {
                        throw new IOException("compressione non riuscita");
                    }
                });
                fb.recycle();
            } catch (Throwable t) {
                err = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            }
            final Uri fo = out;
            final String fe = err;
            final int fw = ow, fh = oh;
            runOnUiThread(() -> {
                try {
                    wait.dismiss();
                } catch (Exception ignored) {
                }
                if (isFinishing()) {
                    return;
                }
                if (fo == null) {
                    Ui.infoDialog(this, "Salvataggio non riuscito", fe == null ? "Errore sconosciuto." : fe);
                } else {
                    showSaved(fo, fw, fh);
                }
            });
        }).start();
    }

    private void showSaved(final Uri uri, int w, int h) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.text(this, "Immagine salvata", 18, Ui.TEXT, true));
        box.addView(Ui.text(this, w + " × " + h + " px\nLa trovi in Immagini › MamoTools.", 14, Ui.DIM, false),
                Ui.lp(this, MATCH, WRAP, 0, 8));
        final Dialog d = newDialog(box, 0.88f);
        LinearLayout br = row();
        br.addView(Ui.btn(this, "Chiudi", Ui.CARD2, Ui.TEXT, v -> d.dismiss()), new LinearLayout.LayoutParams(0, dp(46), 1f));
        br.addView(Ui.btn(this, "Apri", Ui.ACCENT, Color.BLACK, v -> {
            d.dismiss();
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setData(uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(this, "Nessuna app per aprire l'immagine.", Toast.LENGTH_LONG).show();
            }
        }), Ui.lp(this, 0, dp(46), 8, 0, 1f));
        box.addView(br, Ui.lp(this, MATCH, WRAP, 0, 16));
        d.show();
    }

    private interface Writer {
        void write(OutputStream os) throws IOException;
    }

    private Uri saveImage(String name, String mime, Writer w) throws IOException {
        ContentResolver cr = getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Images.Media.MIME_TYPE, mime);
        v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/MamoTools");
        v.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) {
            throw new IOException("impossibile creare il file in Immagini");
        }
        boolean ok = false;
        try {
            try (OutputStream raw = cr.openOutputStream(uri)) {
                if (raw == null) {
                    throw new IOException("impossibile scrivere il file");
                }
                BufferedOutputStream os = new BufferedOutputStream(raw, 64 * 1024);
                w.write(os);
                os.flush();
            }
            ok = true;
        } finally {
            if (ok) {
                ContentValues u = new ContentValues();
                u.put(MediaStore.Images.Media.IS_PENDING, 0);
                cr.update(uri, u, null, null);
            } else {
                cr.delete(uri, null, null);
            }
        }
        return uri;
    }

    private static String baseName(String name) {
        String n = name == null ? "immagine" : name;
        int dot = n.lastIndexOf('.');
        if (dot > 0) {
            n = n.substring(0, dot);
        }
        n = n.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return (n.isEmpty() ? "immagine" : n) + "_mod";
    }
}
