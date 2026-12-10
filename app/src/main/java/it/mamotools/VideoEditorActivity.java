package it.mamotools;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.drawable.RippleDrawable;
import android.view.ViewOutlineProvider;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Editor video semplice: anteprima, timeline, tagli, audio on/off e colonna sonora.
 * L'elaborazione vera e propria e' in {@link VideoProcessor}.
 */
public class VideoEditorActivity extends Activity {

    private static final int REQ_VIDEO = 51;
    private static final int REQ_SOUND = 52;
    private static final int REQ_CLIP = 53, REQ_CLIP_SND = 54, REQ_IMG = 55;
    private java.util.function.Consumer<Uri> clipSndCb;
    private static final int PROXY_SIDE = 960;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    // stato
    private Uri videoUri, soundUri, resultUri;
    private String videoName;
    private long durMs = 0;
    private final List<long[]> cuts = new ArrayList<>();   // ms
    private long markA = -1, markB = -1;
    private long soundDurMs = 0;
    private long soundStartMs = 0, soundPrevMs = 0;
    private long soundFadeInMs = 0, soundFadeOutMs = 0;
    private int soundFadeCurve = 1;
    private TextView fadeInText, fadeOutText;
    private SeekBar fadeInBar, fadeOutBar;
    private TextView[] curveChips;
    private boolean keepAudio = true;
    private boolean mix = false;
    private int dbDown = 12;
    private volatile boolean busy = false;
    private volatile boolean cancelExport = false;
    private Button cancelBtn;
    private boolean soundBarSync = false, soundTestReady = false;
    private boolean stabOn = false, stabRoll = true, stabAccurate = false;
    private int stabPreset = 1;      // 0 leggera, 1 normale, 2 forte, 3 treppiede
    private int stabZoom = 8;        // % massimo
    private LinearLayout stabBox, qualBox;
    private EditText nameEdit;
    private boolean nameEdited = false;
    private String autoName = "";
    private LinearLayout infoBox;
    private TextView[][] infoCells;
    private TextView[] qualChips;
    private TextView qualDesc;
    private boolean[] qualOk = {true, true, true, true};
    private int[] qualSize = {0, 0};   // dimensione massima dichiarata dal codificatore, se inferiore a quella del video
    private Uri qualChecked;
    private int quality = 0;   // 0 massima (predefinita), 1 alta, 2 media, 3 bassa
    private final java.util.List<VideoFx.Item> fxItems = new java.util.ArrayList<>();
    private LinearLayout fxList;
    private TextOverlayView overlay;
    private int dispVw = 0, dispVh = 0;      // dimensioni mostrate (con rotazione utente e ritaglio)
    private int fullVw = 0, fullVh = 0;      // come sopra ma senza ritaglio
    private int baseVw = 0, baseVh = 0;      // dimensioni mostrate dal file originale
    private int extraRot = 0;                // rotazione scelta dall'utente (0/90/180/270)
    private float[] crop = null;             // ritaglio {x, y, larghezza, altezza} in frazioni, null = nessuno
    private TextView rotText;
    private Button cropBtn;
    private TextView[] stabChips;
    private TextView stabZoomText;

    // viste
    private PreviewVideo videoView;
    private MediaPlayer videoPlayer;
    private Timeline timeline;
    private TextView timeCur, timeTot, markText, soundName, soundStartText, dbText, status;
    private Button playBtn, exportBtn, openBtn, soundTestBtn;
    private MarkSeekBar soundStartBar;
    private SeekBar dbBar;
    private RadioGroup modeGroup;
    private RadioButton modeMix;
    private LinearLayout editorBox, soundBox;
    private ProgressBar progress;
    private MediaPlayer soundPlayer;
    private MediaPlayer prevSound;          // colonna sonora riprodotta insieme al video nell'anteprima
    private boolean prevSoundReady = false;

    // clip aggiunte al video: sequenza di tratti (il primo e' il video scelto)
    private static final int C_BTN_ON_CARD = 0xFF3A4252;

    private static final class Piece {
        VideoComposer.Seg s;
        String name;
        String tag = "";        // etichetta scelta dall'utente (mostrata al posto del nome)
        String img;             // se non nulla la clip e' un'immagine: uri dell'immagine originale

        Piece(VideoComposer.Seg s, String name) {
            this.s = s;
            this.name = name;
        }

        Piece meta(Piece o) {
            this.tag = o.tag;
            this.img = o.img;
            return this;
        }

        boolean isImage() {
            return img != null;
        }
    }

    private final List<Piece> pieces = new ArrayList<>();
    private Uri origUri;
    private long origDurMs = 0;
    private int origVw = 0, origVh = 0;
    private LinearLayout clipList;
    private Ui.Loading editLoadBox;
    private float origVol = 1f;
    private TextView origVolText;
    private SeekBar origVolBar;
    private android.widget.Switch stSwitch;
    private SeekBar stabZoomBar;
    private TextView chRollV, chAccV;
    private ProjStore store;
    private String projectId, projectTitle;
    private File compFile;
    private int compSeq = 0;
    private int rebuildGen = 0;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            tick();
            handler.postDelayed(this, 80);
        }
    };

    // ------------------------------------------------------------------------ UI

    private static final int C_BG = 0xFF0F1115, C_CARD = 0xFF1A1D24, C_CARD2 = 0xFF262B35,
            C_ACCENT = 0xFF4DD0E1, C_DANGER = 0xFFFF6B6B, C_TEXT = 0xFFECEFF4, C_DIM = 0xFF9AA3B2;

    private EditText nameEt;
    private boolean settingName;
    private LinearLayout emptyBox, pickCardView;

    // ------------------------------------------------------------------ layout orizzontale
    // In verticale tutto scorre in una colonna. In orizzontale anteprima, comandi di riproduzione e
    // timeline restano fissi a sinistra; il resto sta a destra in una colonna che scorre.
    private ScrollView scrollPortrait;
    private LinearLayout rootBox, prevCard, tlCard, ctlBox, landRoot, landLeft;
    private ScrollView rightScroll;
    private FrameLayout vfBox;
    private LinearLayout timeRowBox;
    private int layoutMode = -1;
    private LinearLayout tlWrap;
    private FrameLayout restoreSlot;
    private TextView restoreBtn;   // 0 verticale, 1 orizzontale

    @Override
    public void onConfigurationChanged(android.content.res.Configuration nc) {
        super.onConfigurationChanged(nc);
        applyLayout();
    }

    private void syncLand() {
        if (landLeft != null) {
            landLeft.setVisibility(editorBox.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);
        }
    }

    private static void detach(View v) {
        if (v != null && v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
    }

    private void applyLayout() {
        int mode = getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE ? 1 : 0;
        if (mode == layoutMode || rootBox == null) {
            return;
        }
        layoutMode = mode;
        detach(vfBox);
        detach(ctlBox);
        detach(tlWrap);
        detach(timeRowBox);
        detach(rootBox);
        if (mode == 0) {
            prevCard.addView(vfBox, 0, new LinearLayout.LayoutParams(MATCH, dp(220)));
            prevCard.addView(ctlBox, 1, new LinearLayout.LayoutParams(MATCH, WRAP));
            tlCard.addView(tlWrap, 1, new LinearLayout.LayoutParams(MATCH, WRAP));
            tlCard.addView(timeRowBox, 2, new LinearLayout.LayoutParams(MATCH, WRAP));
            rootBox.setPadding(dp(16), dp(36), dp(16), dp(28));
            scrollPortrait.addView(rootBox, new ViewGroup.LayoutParams(MATCH, WRAP));
            setContentView(scrollPortrait);
        } else {
            if (landRoot == null) {
                landRoot = new LinearLayout(this);
                landRoot.setOrientation(LinearLayout.HORIZONTAL);
                landLeft = new LinearLayout(this);
                landLeft.setOrientation(LinearLayout.VERTICAL);
                landLeft.setPadding(dp(16), dp(12), dp(8), dp(10));
                rightScroll = new ScrollView(this);
                rightScroll.setFillViewport(true);
                landRoot.addView(landLeft, new LinearLayout.LayoutParams(0, MATCH, 1.35f));
                landRoot.addView(rightScroll, new LinearLayout.LayoutParams(0, MATCH, 1f));
            }
            landLeft.removeAllViews();
            landLeft.addView(vfBox, new LinearLayout.LayoutParams(MATCH, 0, 1f));
            landLeft.addView(ctlBox, new LinearLayout.LayoutParams(MATCH, WRAP));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(MATCH, WRAP);
            tlp.topMargin = dp(8);
            landLeft.addView(tlWrap, tlp);
            landLeft.addView(timeRowBox, new LinearLayout.LayoutParams(MATCH, WRAP));
            rootBox.setPadding(dp(8), dp(16), dp(16), dp(28));
            rightScroll.removeAllViews();
            rightScroll.addView(rootBox, new ViewGroup.LayoutParams(MATCH, WRAP));
            setContentView(landRoot);
            syncLand();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        VideoFx.init(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(36), dp(16), dp(28));
        scroll.addView(root, new ViewGroup.LayoutParams(MATCH, WRAP));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(text("Video Editor", 28, R.color.text, true), new LinearLayout.LayoutParams(0, WRAP, 1f));
        titleRow.addView(btn("i", C_CARD2, C_ACCENT, v -> showKeysDialog()), new LinearLayout.LayoutParams(dp(Ui.ICON_W), dp(Ui.ICON_H)));
        root.addView(titleRow, new LinearLayout.LayoutParams(MATCH, WRAP));
        root.addView(new View(this), new LinearLayout.LayoutParams(MATCH, dp(16)));

        // ---- nome del progetto (e' quello che si vede nell'elenco dei progetti)
        LinearLayout nameCard = card();
        nameCard.addView(sectionTitle("Nome del progetto"));
        nameEt = new EditText(this);
        nameEt.setSingleLine(true);
        nameEt.setTextColor(C_TEXT);
        nameEt.setHintTextColor(C_DIM);
        nameEt.setTextSize(16);
        nameEt.setHint("Senza titolo");
        nameEt.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        nameEt.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        nameEt.setBackground(round(C_CARD2, 12));
        nameEt.setPadding(dp(14), dp(11), dp(14), dp(11));
        nameEt.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence c, int a, int b, int d) {
            }

            @Override
            public void onTextChanged(CharSequence c, int a, int b, int d) {
            }

            @Override
            public void afterTextChanged(android.text.Editable e) {
                if (settingName) {
                    return;
                }
                String t = e.toString().trim();
                projectTitle = t.isEmpty() ? null : t;
                if (projectId != null && videoUri != null) {
                    scheduleAutoSave();      // il nuovo nome compare subito nell'elenco dei progetti
                }
            }
        });
        nameCard.addView(nameEt, new LinearLayout.LayoutParams(MATCH, WRAP));
        pickCardView = nameCard;
        root.addView(nameCard, lp(MATCH, WRAP, 0, 0));

        // ---- progetto vuoto: scelta della prima clip
        emptyBox = card();
        emptyBox.setVisibility(View.GONE);
        emptyBox.addView(sectionTitle("Progetto vuoto"));
        emptyBox.addView(text("Aggiungi la prima clip: un video oppure un'immagine. Poi potrai inserirne altre "
                + "nel punto che vuoi della timeline.", 13, R.color.text_dim, false));
        emptyBox.addView(btn("🎬  Aggiungi un video", C_CARD2, C_ACCENT, v -> pickVideo()), lp(MATCH, dp(50), 0, 12));
        emptyBox.addView(btn("🖼  Aggiungi un'immagine", C_CARD2, C_ACCENT, v -> pickImage()), lp(MATCH, dp(50), 0, 8));
        root.addView(emptyBox, lp(MATCH, WRAP, 0, 10));

        editorBox = new LinearLayout(this);
        editorBox.setOrientation(LinearLayout.VERTICAL);
        editorBox.setVisibility(View.GONE);
        root.addView(editorBox, new LinearLayout.LayoutParams(MATCH, WRAP));

        // ---- anteprima
        LinearLayout prev = card();
        prev.setPadding(dp(12), dp(12), dp(12), dp(12));
        FrameLayout vf = new FrameLayout(this);
        vf.setBackgroundColor(Color.BLACK);
        vf.setClipToOutline(true);
        vf.setBackground(round(Color.BLACK, 14));
        videoView = new PreviewVideo(this);
        vf.addView(videoView, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
        overlay = new TextOverlayView(this);
        overlay.setVideo(videoView);
        overlay.setItems(fxItems);
        vf.addView(overlay, new FrameLayout.LayoutParams(MATCH, MATCH));
        editLoadBox = new Ui.Loading(this, "");
        editLoadBox.setGravity(Gravity.CENTER);
        editLoadBox.setBackgroundColor(0xCC0F1115);
        editLoadBox.setClickable(true);
        editLoadBox.setVisibility(View.GONE);
        vf.addView(editLoadBox, new FrameLayout.LayoutParams(MATCH, MATCH));
        prev.addView(vf, new LinearLayout.LayoutParams(MATCH, dp(220)));
        videoView.setOnPreparedListener(mp -> {
            videoPlayer = mp;
            applyVolumes();
            if (durMs <= 0) {
                durMs = Math.max(1, videoView.getDuration());
            }
            timeline.setDuration(durMs);
            updateTexts();
        });
        videoView.setOnCompletionListener(mp -> {
            playBtn.setText("▶");
            timeline.setPos(durMs);
            soundPause();
        });

        LinearLayout ctl = new LinearLayout(this);
        ctl.setGravity(Gravity.CENTER);
        ctl.setPadding(0, dp(12), 0, 0);
        ctl.addView(roundBtn("|◀", C_BTN_ON_CARD, C_TEXT, 40, 12, v -> seekRel(-33)));
        ctl.addView(roundBtn("−1s", C_BTN_ON_CARD, C_TEXT, 48, 13, v -> seekRel(-1000)), lp(dp(48), dp(48), 12, 0));
        playBtn = roundBtn("▶", C_ACCENT, Color.BLACK, 64, 22, v -> togglePlay());
        ctl.addView(playBtn, lp(dp(64), dp(64), 12, 0));
        ctl.addView(roundBtn("+1s", C_BTN_ON_CARD, C_TEXT, 48, 13, v -> seekRel(1000)), lp(dp(48), dp(48), 12, 0));
        ctl.addView(roundBtn("▶|", C_BTN_ON_CARD, C_TEXT, 40, 12, v -> seekRel(33)), lp(dp(40), dp(40), 12, 0));
        prev.addView(ctl, new LinearLayout.LayoutParams(MATCH, WRAP));

        cropBtn = btn("✂  Ruota e ritaglia", C_CARD2, C_ACCENT, v -> cropDialog());
        prev.addView(cropBtn, lp(MATCH, dp(Ui.H_BTN), 0, 14));
        editorBox.addView(prev, lp(MATCH, WRAP, 0, 12));

        // ---- timeline e tagli
        LinearLayout tl = card();
        tl.addView(sectionTitle("Timeline"));
        timeline = new Timeline(this);
        timeline.setClipToOutline(true);
        timeline.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(10));
            }
        });
        timeline.onPos = () -> updateCurrentClip(false);
        timeline.setOnSeek(ms -> {
            seekExact(ms);
            updateTexts();
        });
        timeline.setOnCutTap((a, b) -> updateRestoreBtn());
        tlWrap = new LinearLayout(this);
        tlWrap.setOrientation(LinearLayout.VERTICAL);
        restoreSlot = new FrameLayout(this);
        restoreSlot.setVisibility(View.GONE);
        tlWrap.addView(restoreSlot, new LinearLayout.LayoutParams(MATCH, dp(34)));
        tlWrap.addView(timeline, new LinearLayout.LayoutParams(MATCH, dp(68)));
        restoreBtn = text("↩  Ripristina", 12, R.color.accent, true);
        restoreBtn.setGravity(Gravity.CENTER);
        restoreBtn.setPadding(dp(12), 0, dp(12), 0);
        restoreBtn.setBackground(Ui.round(this, Ui.CARD2, 100));
        restoreBtn.setClickable(true);
        restoreBtn.setOnClickListener(v -> restoreSelectedCut());
        restoreSlot.addView(restoreBtn, new FrameLayout.LayoutParams(WRAP, dp(28), Gravity.TOP | Gravity.START));
        tl.addView(tlWrap, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setPadding(dp(2), dp(8), dp(2), 0);
        timeCur = text("0:00.0", 14, R.color.text, true);
        timeTot = text("0:00.0", 14, R.color.text_dim, true);
        timeTot.setGravity(Gravity.END);
        timeRow.addView(timeCur, new LinearLayout.LayoutParams(0, WRAP, 1f));
        timeRow.addView(timeTot, new LinearLayout.LayoutParams(0, WRAP, 1f));
        tl.addView(timeRow, new LinearLayout.LayoutParams(MATCH, WRAP));
        markText = text("", 13, R.color.text_dim, false);
        markText.setPadding(0, dp(10), 0, dp(8));
        tl.addView(markText);

        LinearLayout r1 = new LinearLayout(this);
        r1.addView(btn("[  Inizio", C_CARD2, C_TEXT, v -> markStart()), lp(0, dp(Ui.H_BTN), 0, 0, 1f));
        r1.addView(btn("Fine  ]", C_CARD2, C_TEXT, v -> markEnd()), lp(0, dp(Ui.H_BTN), 8, 0, 1f));
        tl.addView(r1, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout r2 = new LinearLayout(this);
        r2.addView(btn("✂  Taglia la selezione", C_DANGER, Color.BLACK, v -> addCut()),
                lp(0, dp(Ui.H_BTN), 0, 8, 1.6f));
        r2.addView(btn("↶  Annulla", C_CARD2, C_TEXT, v -> undoCut()), lp(0, dp(Ui.H_BTN), 8, 8, 1f));
        tl.addView(r2, new LinearLayout.LayoutParams(MATCH, WRAP));
        tl.addView(btn("🧹  Compatta: elimina le parti tagliate", C_CARD2, C_ACCENT, v -> confirmCompact()),
                lp(MATCH, dp(46), 0, 8));
        tl.addView(btn("🎞  Aggiungi clip nel punto del cursore", C_CARD2, C_ACCENT, v -> pickClip()),
                lp(MATCH, dp(46), 0, 8));
        editorBox.addView(tl, lp(MATCH, WRAP, 0, 12));

        // ---- clip
        LinearLayout cc = card();
        cc.addView(sectionTitle("Clip"));
        clipList = new LinearLayout(this);
        clipList.setOrientation(LinearLayout.VERTICAL);
        cc.addView(clipList, new LinearLayout.LayoutParams(MATCH, WRAP));
        editorBox.addView(cc, lp(MATCH, WRAP, 0, 12));

        // ---- audio
        LinearLayout au = card();
        au.addView(sectionTitle("Audio"));
        store = new ProjStore(this, "video");
        origVolText = text("", 15, R.color.text, false);
        au.addView(origVolText);
        origVolBar = seek(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                origVol = p * 0.05f;
                keepAudio = origVol > 0.001f;
                origVolText.setText(p == 0 ? "Audio del video: muto"
                        : "Volume dell'audio del video: " + (p * 5) + "%" + (p == 20 ? " (originale)" : ""));
                updateModeAvailability();
                applyVolumes();
            }
        });
        origVolBar.setMax(60);          // 0..300%
        origVolBar.setProgress(20);
        au.addView(origVolBar, new LinearLayout.LayoutParams(MATCH, WRAP));

        // ---- colonna sonora (nella stessa scheda dell'audio)
        LinearLayout so = au;
        TextView soTitle = text("Colonna sonora", 13, R.color.text_dim, true);
        soTitle.setPadding(0, dp(18), 0, dp(8));
        so.addView(soTitle);
        LinearLayout soundRow = new LinearLayout(this);
        soundRow.setGravity(Gravity.CENTER_VERTICAL);
        soundRow.addView(btn("♪  Scegli audio", C_CARD2, C_TEXT, v -> pickSound()),
                new LinearLayout.LayoutParams(WRAP, dp(Ui.H_BTN)));
        soundName = text("Nessuna", 13, R.color.text_dim, false);
        soundName.setPadding(dp(12), 0, dp(8), 0);
        soundName.setSingleLine(true);
        soundName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        soundRow.addView(soundName, new LinearLayout.LayoutParams(0, WRAP, 1f));
        soundRow.addView(btn("✕", C_CARD2, C_DANGER, v -> clearSound()),
                new LinearLayout.LayoutParams(dp(Ui.H_BTN), dp(Ui.H_BTN)));
        so.addView(soundRow, new LinearLayout.LayoutParams(MATCH, WRAP));

        soundBox = new LinearLayout(this);
        soundBox.setOrientation(LinearLayout.VERTICAL);
        soundBox.setVisibility(View.GONE);
        so.addView(soundBox, new LinearLayout.LayoutParams(MATCH, WRAP));

        soundStartText = text("", 14, R.color.text, false);
        soundStartText.setPadding(0, dp(14), 0, 0);
        soundBox.addView(soundStartText);
        soundStartBar = new MarkSeekBar(this);
        soundStartBar.setProgressTintList(ColorStateList.valueOf(C_ACCENT));
        soundStartBar.setThumbTintList(ColorStateList.valueOf(C_ACCENT));
        soundStartBar.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                if (soundBarSync) {
                    return;
                }
                soundPrevMs = p * 100L;
                if (user && soundPlayer != null && soundTestReady) {
                    try {
                        soundPlayer.seekTo((int) soundPrevMs);
                    } catch (Exception ignored) {
                    }
                }
                updateTexts();
            }
        });
        soundBox.addView(soundStartBar, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout trRow = new LinearLayout(this);
        trRow.setBaselineAligned(false);
        soundTestBtn = btn("▶  Ascolta", C_CARD2, C_ACCENT, v -> toggleSoundTest());
        trRow.addView(soundTestBtn, lp(0, dp(Ui.H_BTN), 0, 0, 1f));
        trRow.addView(btn("⚑  Parti da qui", C_CARD2, C_TEXT, v -> setSoundStartHere()),
                lp(0, dp(Ui.H_BTN), 8, 0, 1.3f));
        soundBox.addView(trRow, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView ml = text("Come usarla", 13, R.color.text_dim, false);
        ml.setPadding(0, dp(16), 0, dp(2));
        soundBox.addView(ml);
        modeGroup = new RadioGroup(this);
        RadioButton replace = radio("Sostituisci l'audio originale", 2001);
        modeMix = radio("Aggiungi all'originale (abbassato)", 2002);
        modeGroup.addView(replace);
        modeGroup.addView(modeMix);
        modeGroup.check(2001);
        modeGroup.setOnCheckedChangeListener((g, id) -> {
            mix = id == 2002;
            updateModeAvailability();
            applyVolumes();
        });
        soundBox.addView(modeGroup, new LinearLayout.LayoutParams(MATCH, WRAP));

        dbText = text("", 14, R.color.text, false);
        dbText.setPadding(0, dp(8), 0, 0);
        soundBox.addView(dbText);
        dbBar = seek(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                dbDown = p + 3;
                updateTexts();
                applyVolumes();
            }
        });
        dbBar.setMax(27);          // 3..30 dB
        dbBar.setProgress(dbDown - 3);
        soundBox.addView(dbBar, new LinearLayout.LayoutParams(MATCH, WRAP));

        // dissolvenze della colonna sonora
        TextView fl = text("Dissolvenze della colonna sonora", 13, R.color.text_dim, false);
        fl.setPadding(0, dp(18), 0, dp(2));
        soundBox.addView(fl);
        fadeInText = text("", 14, R.color.text, false);
        fadeInText.setPadding(0, dp(6), 0, 0);
        soundBox.addView(fadeInText);
        fadeInBar = seek(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                soundFadeInMs = p * 100L;
                updateTexts();
                applyVolumes();
            }
        });
        fadeInBar.setMax(150);       // 0..15 s
        soundBox.addView(fadeInBar, new LinearLayout.LayoutParams(MATCH, WRAP));
        fadeOutText = text("", 14, R.color.text, false);
        fadeOutText.setPadding(0, dp(6), 0, 0);
        soundBox.addView(fadeOutText);
        fadeOutBar = seek(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                soundFadeOutMs = p * 100L;
                updateTexts();
                applyVolumes();
            }
        });
        fadeOutBar.setMax(150);
        soundBox.addView(fadeOutBar, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout curveRow = new LinearLayout(this);
        curveChips = new TextView[2];
        String[] cn = {"Lineare", "Morbida"};
        for (int i = 0; i < 2; i++) {
            final int ci = i;
            curveChips[i] = Ui.chip(this, cn[i]);
            curveChips[i].setTextSize(12);
            curveChips[i].setOnClickListener(v -> {
                soundFadeCurve = ci;
                styleCurve();
                applyVolumes();
            });
            curveRow.addView(curveChips[i], Ui.lp(this, 0, dp(40), i == 0 ? 0 : 6, 0, 1f));
        }
        soundBox.addView(curveRow, lp(MATCH, WRAP, 0, 10));
        TextView fnote = text("Lineare: il volume sale e scende in modo costante. Morbida: parte e finisce piano. "
                + "L'uscita finisce alla fine del video; 0 = nessuna dissolvenza.", 12, R.color.text_dim, false);
        fnote.setPadding(0, dp(6), 0, 0);
        soundBox.addView(fnote);
        styleCurve();
        editorBox.addView(au, lp(MATCH, WRAP, 0, 12));

        // ---- effetti e testo
        LinearLayout fx = card();
        fx.addView(sectionTitle("Effetti e testo"));
        fx.addView(new View(this), new LinearLayout.LayoutParams(MATCH, dp(10)));
        LinearLayout fxRow = new LinearLayout(this);
        fxRow.addView(btn("✦  Effetto", C_CARD2, C_ACCENT, v -> addFx(false)),
                new LinearLayout.LayoutParams(0, dp(46), 1f));
        fxRow.addView(btn("T  Testo", C_CARD2, C_ACCENT, v -> addFx(true)), lp(0, dp(46), 8, 0, 1f));
        fx.addView(fxRow, new LinearLayout.LayoutParams(MATCH, WRAP));
        fxList = new LinearLayout(this);
        fxList.setOrientation(LinearLayout.VERTICAL);
        fx.addView(fxList, new LinearLayout.LayoutParams(MATCH, WRAP));
        editorBox.addView(fx, lp(MATCH, WRAP, 0, 12));
        refreshFx();

        // ---- stabilizzazione
        LinearLayout st = card();
        LinearLayout stHead = new LinearLayout(this);
        stHead.setGravity(Gravity.CENTER_VERTICAL);
        stHead.addView(sectionTitle("Stabilizzazione"), new LinearLayout.LayoutParams(0, WRAP, 1f));
        android.widget.Switch stSw = new android.widget.Switch(this);
        stSwitch = stSw;
        stSw.setOnCheckedChangeListener((b, on) -> {
            stabOn = on;
            updateQualityVisibility();
            stabBox.setVisibility(on ? View.VISIBLE : View.GONE);
        });
        stHead.addView(stSw);
        st.addView(stHead, new LinearLayout.LayoutParams(MATCH, WRAP));
        stabBox = new LinearLayout(this);
        stabBox.setOrientation(LinearLayout.VERTICAL);
        stabBox.setVisibility(View.GONE);
        st.addView(stabBox, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView sl = text("Intensita'", 13, R.color.text_dim, false);
        sl.setPadding(0, dp(8), 0, dp(6));
        stabBox.addView(sl);
        LinearLayout chipRow = new LinearLayout(this);
        String[] pn = {"Leggera", "Normale", "Forte", "Treppiede"};
        stabChips = new TextView[4];
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            stabChips[i] = Ui.chip(this, pn[i]);
            stabChips[i].setTextSize(12);
            stabChips[i].setOnClickListener(v -> {
                stabPreset = idx;
                styleStab();
            });
            chipRow.addView(stabChips[i], Ui.lp(this, 0, dp(40), i == 0 ? 0 : 6, 0, 1f));
        }
        stabBox.addView(chipRow, new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView sh = text("Leggera segue i movimenti volontari; Treppiede cerca di tenere l'inquadratura "
                + "quasi ferma.", 11, R.color.text_dim, false);
        sh.setPadding(0, dp(6), 0, 0);
        stabBox.addView(sh);

        stabZoomText = text("", 14, R.color.text, false);
        stabZoomText.setPadding(0, dp(14), 0, 0);
        stabBox.addView(stabZoomText);
        SeekBar zb = seek(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                stabZoom = p + 2;
                styleStab();
            }
        });
        stabZoomBar = zb;
        zb.setMax(23);
        zb.setProgress(stabZoom - 2);
        stabBox.addView(zb, new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout opt = new LinearLayout(this);
        final TextView chRoll = Ui.chip(this, "Correggi inclinazione");
        final TextView chAcc = Ui.chip(this, "Analisi accurata");
        chRollV = chRoll;
        chAccV = chAcc;
        chRoll.setTextSize(12);
        chAcc.setTextSize(12);
        chRoll.setOnClickListener(v -> {
            stabRoll = !stabRoll;
            Ui.styleChip(this, chRoll, stabRoll);
        });
        chAcc.setOnClickListener(v -> {
            stabAccurate = !stabAccurate;
            Ui.styleChip(this, chAcc, stabAccurate);
        });
        Ui.styleChip(this, chRoll, stabRoll);
        Ui.styleChip(this, chAcc, stabAccurate);
        opt.addView(chRoll, Ui.lp(this, 0, dp(40), 0, 0, 1f));
        opt.addView(chAcc, Ui.lp(this, 0, dp(40), 8, 0, 1f));
        stabBox.addView(opt, lp(MATCH, WRAP, 0, 12));
        TextView sn = text("Il video viene ricodificato (ci vuole piu' tempo, circa 1-2 volte la durata) e "
                + "ingrandito leggermente per nascondere i bordi. Lo zoom massimo limita quanto "
                + "puo' correggere.", 11, R.color.text_dim, false);
        sn.setPadding(0, dp(8), 0, 0);
        stabBox.addView(sn);
        styleStab();
        editorBox.addView(st, lp(MATCH, WRAP, 0, 12));

        // ---- esportazione
        LinearLayout ex = card();
        LinearLayout exHead = new LinearLayout(this);
        exHead.setGravity(Gravity.CENTER_VERTICAL);
        exHead.addView(sectionTitle("Esporta"), new LinearLayout.LayoutParams(0, WRAP, 1f));
        Button infoBtn = btn("i", C_CARD2, C_ACCENT, vv -> Ui.infoDialog(this, "Come funziona l'esportazione",
                "I tagli non ricodificano il video: la qualita' resta identica e il salvataggio e' veloce. "
                + "Con stabilizzazione, effetti o testo invece il video viene ricodificato, ed e' per questo "
                + "che puoi scegliere la qualita'.\n\n"
                + "Senza ricodifica il punto di taglio puo' slittare all'indietro fino al fotogramma chiave "
                + "precedente (di solito meno di 1 secondo).\n\n"
                + "Una colonna sonora piu' corta del video lascia il resto in silenzio (o con il solo audio "
                + "originale)."));
        infoBtn.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC));
        infoBtn.setTextSize(16);
        exHead.addView(infoBtn, new LinearLayout.LayoutParams(dp(Ui.ICON_W), dp(Ui.ICON_H)));
        ex.addView(exHead, new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView nl = text("Nome del file", 13, R.color.text, true);
        nl.setPadding(0, dp(8), 0, dp(6));
        ex.addView(nl);
        nameEdit = new EditText(this);
        nameEdit.setSingleLine(true);
        nameEdit.setTextColor(C_TEXT);
        nameEdit.setHintTextColor(0xFF8A93A3);
        nameEdit.setTextSize(14);
        nameEdit.setBackground(round(C_CARD2, 12));
        nameEdit.setPadding(dp(14), dp(10), dp(14), dp(10));
        nameEdit.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        nameEdit.setText(defaultName());
        nameEdit.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence c, int a1, int b1, int c1) {
            }

            @Override
            public void onTextChanged(CharSequence c, int a1, int b1, int c1) {
            }

            @Override
            public void afterTextChanged(android.text.Editable e) {
                nameEdited = !e.toString().equals(autoName);
            }
        });
        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        nameRow.addView(nameEdit, new LinearLayout.LayoutParams(0, WRAP, 1f));
        nameRow.addView(text(".mp4", 14, R.color.text_dim, false), lp(WRAP, WRAP, 8, 0));
        ex.addView(nameRow, new LinearLayout.LayoutParams(MATCH, WRAP));

        qualBox = new LinearLayout(this);
        qualBox.setOrientation(LinearLayout.VERTICAL);
        TextView ql = text("Qualita' del video", 13, R.color.text, true);
        ql.setPadding(0, dp(14), 0, 0);
        qualBox.addView(ql);
        LinearLayout qRow = new LinearLayout(this);
        qualChips = new TextView[4];
        String[] qn = {"Massima", "Alta", "Media", "Bassa"};
        for (int i = 0; i < 4; i++) {
            final int qi = i;
            qualChips[i] = Ui.chip(this, qn[i]);
            qualChips[i].setTextSize(13);
            qualChips[i].setOnClickListener(v -> {
                if (!qualOk[qi]) {
                    Toast.makeText(this, "Questo livello non e' supportato dal codificatore del telefono per un video di questa "
                            + "dimensione. Scegli un livello piu' basso.", Toast.LENGTH_LONG).show();
                    return;
                }
                quality = qi;
                styleQuality();
            });
            qRow.addView(qualChips[i], Ui.lp(this, 0, dp(40), i == 0 ? 0 : 6, 0, 1f));
        }
        qualBox.addView(qRow, lp(MATCH, WRAP, 0, 6));
        qualDesc = text("", 11, R.color.text_dim, false);
        qualDesc.setPadding(0, dp(6), 0, 0);
        qualBox.addView(qualDesc);
        ex.addView(qualBox, new LinearLayout.LayoutParams(MATCH, WRAP));
        styleQuality();
        updateQualityVisibility();

        exportBtn = btn("Esporta video", C_ACCENT, Color.BLACK, v -> export());
        exportBtn.setTextSize(16);
        LinearLayout exRow = new LinearLayout(this);
        exRow.setBaselineAligned(false);
        exRow.addView(exportBtn, lp(0, dp(54), 0, 0, 1f));
        Button saveBtn = btn("Salva progetto", C_CARD2, C_ACCENT, v -> saveProject());
        saveBtn.setTextSize(16);
        exRow.addView(saveBtn, lp(0, dp(54), 8, 0, 1f));
        ex.addView(exRow, lp(MATCH, WRAP, 0, 16));
        cancelBtn = btn("Annulla esportazione", C_CARD2, C_DANGER, v -> {
            cancelExport = true;
            cancelBtn.setEnabled(false);
            status.setText("Annullamento in corso...");
        });
        cancelBtn.setVisibility(View.GONE);
        ex.addView(cancelBtn, lp(MATCH, dp(46), 0, 8));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(ColorStateList.valueOf(C_ACCENT));
        progress.setVisibility(View.GONE);
        ex.addView(progress, lp(MATCH, WRAP, 0, 8));

        status = text("", 14, R.color.text, false);
        status.setPadding(0, dp(10), 0, 0);
        ex.addView(status);

        openBtn = btn("Apri il video salvato", C_CARD2, C_ACCENT, v -> openResult());
        openBtn.setVisibility(View.GONE);
        ex.addView(openBtn, lp(MATCH, dp(46), 0, 10));

        // tabella informazioni: originale / esportato
        infoBox = new LinearLayout(this);
        infoBox.setOrientation(LinearLayout.VERTICAL);
        infoBox.setBackground(round(C_CARD2, 12));
        infoBox.setPadding(dp(14), dp(10), dp(14), dp(10));
        infoBox.setVisibility(View.GONE);
        String[] labels = {"", "Dimensione", "Risoluzione", "Fotogrammi", "Bitrate", "Durata"};
        infoCells = new TextView[labels.length][3];
        for (int r = 0; r < labels.length; r++) {
            LinearLayout row = new LinearLayout(this);
            for (int c2 = 0; c2 < 3; c2++) {
                String t = c2 == 0 ? labels[r] : (r == 0 ? (c2 == 1 ? "Originale" : "Esportato") : "—");
                TextView tv = text(t, 12, r == 0 || c2 == 0 ? R.color.text_dim : R.color.text, r == 0);
                if (c2 > 0) {
                    tv.setGravity(Gravity.END);
                }
                infoCells[r][c2] = tv;
                row.addView(tv, new LinearLayout.LayoutParams(0, WRAP, c2 == 0 ? 1.0f : 1.1f));
            }
            infoBox.addView(row, lp(MATCH, WRAP, 0, r == 0 ? 0 : 6));
        }
        ex.addView(infoBox, lp(MATCH, WRAP, 0, 14));
        editorBox.addView(ex, lp(MATCH, WRAP, 0, 12));



        scrollPortrait = scroll;
        rootBox = root;
        vfBox = vf;
        ctlBox = ctl;
        timeRowBox = timeRow;
        prevCard = prev;
        tlCard = tl;
        applyLayout();
        updateTexts();

        // aperto da "Apri con" dal telefono
        Intent in = getIntent();
        if (in != null && in.getStringExtra("project") != null) {
            loadProject(in.getStringExtra("project"));
        } else if (in != null && in.getBooleanExtra("empty", false)) {
            emptyBox.setVisibility(View.VISIBLE);
        } else if (in != null && in.getData() != null && Intent.ACTION_VIEW.equals(in.getAction())) {
            Uri d = in.getData();
            String nm = queryName(d);
            String last = d.getLastPathSegment() == null ? "" : d.getLastPathSegment();
            String type = in.getType() != null ? in.getType() : getContentResolver().getType(d);
            boolean isVideoType = type != null && type.startsWith("video/");
            if (nm.toLowerCase(Locale.ROOT).endsWith(".mamovideo")
                    || last.toLowerCase(Locale.ROOT).endsWith(".mamovideo") || !isVideoType) {
                // anche i file ricevuti da WhatsApp & co. (senza estensione nel percorso) arrivano qui
                importProject(d);
            } else {
                loadVideo(d);
            }
        }
    }

    // ---- componenti grafici

    /** Bottone arrotondato con ombra di tocco e aspetto spento quando disabilitato. */
    private final class RoundButton extends Button {
        RoundButton(Context c) {
            super(c);
        }

        @Override
        public void setEnabled(boolean e) {
            super.setEnabled(e);
            setAlpha(e ? 1f : 0.4f);
        }
    }

    /** Tasto tondo (cerchio di 'size' dp). */
    private Button roundBtn(String label, int bg, int fg, int size, int sp, View.OnClickListener l) {
        Button b = new RoundButton(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setTextSize(sp);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(0, 0, 0, 0);
        b.setStateListAnimator(null);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(bg);
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(0xFFFFFFFF);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), g, mask));
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return b;
    }

    private Button btn(String label, int bg, int fg, View.OnClickListener l) {
        Button b = new RoundButton(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(12), 0, dp(12), 0);
        b.setStateListAnimator(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), round(bg, 12), null));
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(C_CARD, 16));
        c.setPadding(dp(16), dp(14), dp(16), dp(16));
        return c;
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int leftDp, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.leftMargin = dp(leftDp);
        p.topMargin = dp(topDp);
        return p;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int leftDp, int topDp, float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h, weight);
        p.leftMargin = dp(leftDp);
        p.topMargin = dp(topDp);
        return p;
    }

    /** Barra di scorrimento con un segno (bandierina) nel punto scelto come inizio della colonna sonora. */
    private static final class MarkSeekBar extends SeekBar {
        private long mark = -1;       // in unita' di avanzamento della barra
        private final Paint mp = new Paint(Paint.ANTI_ALIAS_FLAG);

        MarkSeekBar(Context c) {
            super(c);
        }

        void setMark(long m) {
            if (m != mark) {
                mark = m;
                invalidate();
            }
        }

        @Override
        protected synchronized void onDraw(Canvas c) {
            super.onDraw(c);
            if (mark < 0 || getMax() <= 0) {
                return;
            }
            float d = getResources().getDisplayMetrics().density;
            float l = getPaddingLeft(), r = getWidth() - getPaddingRight();
            float x = l + (r - l) * Math.min(1f, mark / (float) getMax());
            float cy = getHeight() / 2f;
            mp.setColor(0xFFFFB74D);
            mp.setStyle(Paint.Style.FILL);
            c.drawRect(x - 1.5f * d, cy - 11 * d, x + 1.5f * d, cy + 11 * d, mp);
            android.graphics.Path flag = new android.graphics.Path();
            flag.moveTo(x + 1.5f * d, cy - 11 * d);
            flag.lineTo(x + 10 * d, cy - 7 * d);
            flag.lineTo(x + 1.5f * d, cy - 3 * d);
            flag.close();
            c.drawPath(flag, mp);
        }
    }

    private SeekBar seek(SeekBar.OnSeekBarChangeListener l) {
        SeekBar sb = new SeekBar(this);
        sb.setProgressTintList(ColorStateList.valueOf(C_ACCENT));
        sb.setThumbTintList(ColorStateList.valueOf(C_ACCENT));
        sb.setOnSeekBarChangeListener(l);
        return sb;
    }

    private RadioButton radio(String label, int id) {
        RadioButton r = new RadioButton(this);
        r.setId(id);
        r.setText(label);
        r.setTextColor(C_TEXT);
        r.setTextSize(14);
        r.setButtonTintList(ColorStateList.valueOf(C_ACCENT));
        return r;
    }

    // ------------------------------------------------------------------------ scelta file

    private void pickVideo() {
        if (busy) {
            return;
        }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("video/*");
        try {
            startActivityForResult(i, REQ_VIDEO);
        } catch (Exception e) {
            Toast.makeText(this, "Impossibile aprire il selettore di file.", Toast.LENGTH_LONG).show();
        }
    }

    private void pickSound() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("audio/*");
        try {
            startActivityForResult(i, REQ_SOUND);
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
        Uri uri = data.getData();
        ProjStore.keep(this, uri);
        if (req == REQ_VIDEO) {
            projectId = null;
            loadVideo(uri);
        } else if (req == REQ_SOUND) {
            loadSound(uri);
        } else if (req == REQ_IMG) {
            imageDialog(uri);
        } else if (req == REQ_CLIP) {
            addClip(uri);
        } else if (req == REQ_CLIP_SND) {
            if (clipSndCb != null) {
                clipSndCb.accept(uri);
            }
        }
    }



    // ------------------------------------------------------------------------ progetti

    private void saveProject() {
        if (busy || videoUri == null || origUri == null) {
            return;
        }
        if (projectId != null) {
            doSaveProject(projectTitle);
            return;
        }
        if (projectTitle != null && !projectTitle.isEmpty()) {
            doSaveProject(projectTitle);     // il nome e' gia' stato scritto nel campo in alto
            return;
        }
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setTextColor(C_TEXT);
        et.setTextSize(15);
        et.setBackground(round(C_CARD2, 12));
        et.setPadding(dp(14), dp(10), dp(14), dp(10));
        et.setText(FileUtil.baseName(videoName == null ? "Progetto" : videoName));
        et.selectAll();
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(C_CARD, 20));
        box.setPadding(dp(20), dp(20), dp(20), dp(16));
        box.addView(text("Salva il progetto", 18, R.color.text, true));
        TextView hint = text("Nome del progetto", 13, R.color.text_dim, false);
        hint.setPadding(0, dp(10), 0, dp(6));
        box.addView(hint);
        box.addView(et, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout br = new LinearLayout(this);
        br.addView(btn("Annulla", C_CARD2, C_TEXT, v -> d.dismiss()), lp(0, dp(46), 0, 0, 1f));
        br.addView(btn("Salva", C_ACCENT, Color.BLACK, v -> {
            String t = et.getText().toString().trim();
            d.dismiss();
            doSaveProject(t.isEmpty() ? "Progetto" : t);
        }), lp(0, dp(46), 8, 0, 1f));
        box.addView(br, lp(MATCH, WRAP, 0, 16));
        d.setContentView(box);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            w.setDimAmount(0.6f);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.92f), WRAP);
            w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        d.show();
    }

    private void doSaveProject(String title) {
        doSaveProject(title, false);
    }

    /** Mostra il nome nel campo (senza far scattare il salvataggio); se manca, suggerisce quello del file. */
    private void setProjectName(String title, String fallbackFile) {
        settingName = true;
        nameEt.setText(title == null ? "" : title);
        nameEt.setHint(fallbackFile == null || fallbackFile.isEmpty() ? "Senza titolo"
                : FileUtil.baseName(fallbackFile));
        settingName = false;
    }

    private boolean autoOk = true;
    private final Runnable autoSaveRun = this::autoSave;

    /** Salva il lavoro dopo qualche secondo senza modifiche (e in uscita), senza dialoghi. */
    private void scheduleAutoSave() {
        handler.removeCallbacks(autoSaveRun);
        handler.postDelayed(autoSaveRun, 4000);
    }

    /** Ci sono modifiche che meritano di essere salvate anche se il progetto non e' mai stato salvato? */
    private boolean hasEdits() {
        if (!fxItems.isEmpty() || !cuts.isEmpty() || pieces.size() != 1 || stabOn || crop != null
                || extraRot != 0 || soundUri != null || markA >= 0 || markB >= 0) {
            return true;
        }
        VideoComposer.Seg s = pieces.get(0).s;
        return !s.isPlain() || s.startUs != 0 || s.endUs != origDurMs * 1000 || s.snd != null;
    }

    /** Salvataggio automatico: il progetto esistente viene aggiornato, uno nuovo nasce solo se ci sono modifiche. */
    private void autoSave() {
        handler.removeCallbacks(autoSaveRun);
        if (!autoOk || videoUri == null || origUri == null || pieces.isEmpty() || timeline == null) {
            return;
        }
        if (projectId != null) {
            doSaveProject(projectTitle != null ? projectTitle : "Progetto", true);
        } else if (hasEdits()) {
            doSaveProject(projectTitle != null && !projectTitle.isEmpty() ? projectTitle
                    : FileUtil.baseName(videoName == null ? "Progetto" : videoName), true);
        }
    }

    private void doSaveProject(String title, boolean silent) {
        try {
            String id = projectId != null ? projectId : ProjStore.newId();
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("title", title);
            o.put("origUri", origUri.toString());
            ProjStore.keep(this, origUri);
            org.json.JSONArray pa = new org.json.JSONArray();
            for (Piece pc : pieces) {
                org.json.JSONObject p = new org.json.JSONObject();
                p.put("uri", pc.s.uri.toString());
                ProjStore.keep(this, pc.s.uri);
                p.put("name", pc.name);
                if (!pc.tag.isEmpty()) {
                    p.put("tag", pc.tag);
                }
                if (pc.img != null) {
                    p.put("img", pc.img);
                }
                p.put("startUs", pc.s.startUs);
                p.put("endUs", pc.s.endUs);
                p.put("trans", pc.s.trans);
                org.json.JSONArray tpa = new org.json.JSONArray();
                for (float f : pc.s.tp) {
                    tpa.put((double) f);
                }
                p.put("tp", tpa);
                p.put("transUs", pc.s.transUs);
                p.put("speed", (double) pc.s.speed);
                p.put("reverse", pc.s.reverse);
                p.put("vol", (double) pc.s.vol);
                p.put("mirH", pc.s.mirH);
                p.put("mirV", pc.s.mirV);
                p.put("look", pc.s.look);
                if (pc.s.exposure != 0f) {
                    p.put("exposure", (double) pc.s.exposure);
                }
                p.put("rot", pc.s.rot);
                org.json.JSONArray za = new org.json.JSONArray();
                for (float f : pc.s.zoom) {
                    za.put((double) f);
                }
                p.put("zoom", za);
                if (pc.s.snd != null) {
                    p.put("snd", pc.s.snd.toString());
                    ProjStore.keep(this, pc.s.snd);
                    p.put("sndDurUs", pc.s.sndDurUs);
                    p.put("sndStartUs", pc.s.sndStartUs);
                    p.put("sndFadeInUs", pc.s.sndFadeInUs);
                    p.put("sndFadeOutUs", pc.s.sndFadeOutUs);
                    p.put("sndCurve", pc.s.sndCurve);
                    p.put("sndMode", pc.s.sndMode);
                }
                pa.put(p);
            }
            o.put("pieces", pa);
            o.put("videoName", videoName);
            o.put("extraRot", extraRot);
            if (crop != null) {
                org.json.JSONArray cj = new org.json.JSONArray();
                for (float cv : crop) {
                    cj.put((double) cv);
                }
                o.put("crop", cj);
            }
            org.json.JSONArray ca = new org.json.JSONArray();
            for (long[] c : cuts) {
                ca.put(new org.json.JSONArray().put(c[0]).put(c[1]));
            }
            o.put("cuts", ca);
            o.put("markA", markA);
            o.put("markB", markB);
            org.json.JSONArray fa = new org.json.JSONArray();
            for (VideoFx.Item it : fxItems) {
                fa.put(it.toJson());
            }
            o.put("fx", fa);
            o.put("keepAudio", keepAudio);
            o.put("origVol", (double) origVol);
            o.put("mix", mix);
            o.put("dbDown", dbDown);
            if (soundUri != null) {
                o.put("soundUri", soundUri.toString());
                ProjStore.keep(this, soundUri);
                o.put("soundStartMs", soundStartMs);
                o.put("soundFadeIn", soundFadeInMs);
                o.put("soundFadeOut", soundFadeOutMs);
                o.put("soundFadeCurve", soundFadeCurve);
            }
            o.put("stabOn", stabOn);
            o.put("stabRoll", stabRoll);
            o.put("stabAccurate", stabAccurate);
            o.put("stabPreset", stabPreset);
            o.put("stabZoom", stabZoom);
            o.put("quality", quality);
            o.put("pos", timeline.pos);
            o.put("nameEdited", nameEdited);
            if (nameEdited) {
                o.put("outName", nameEdit.getText().toString());
            }
            o.put("summary", fmt(keptTotal()) + " · " + pieces.size() + (pieces.size() == 1 ? " clip" : " clip")
                    + (fxItems.isEmpty() ? "" : " · " + fxItems.size() + " effetti/testi"));
            store.write(id, o);
            projectId = id;
            projectTitle = title;
            if (!title.equals(nameEt.getText().toString().trim())) {
                setProjectName(title, videoName);
            }
            if (!silent) {
                Toast.makeText(this, "Progetto salvato: " + title, Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            if (!silent) {
                Toast.makeText(this, "Salvataggio del progetto non riuscito.", Toast.LENGTH_LONG).show();
            }
        }
    }

    /** Apre un file .mamovideo ricevuto da fuori (Apri con): lo copia tra i progetti e lo carica. */
    private void importProject(final Uri uri) {
        boolean embedded;
        try {
            embedded = ProjStore.isEmbedded(this, uri);
        } catch (Exception e) {
            Ui.infoDialog(this, "Progetto non leggibile", "Non riesco ad aprire questo file"
                    + (e.getMessage() != null ? ": " + e.getMessage() : "."));
            return;
        }
        if (embedded) {
            importEmbedded(uri);
            return;
        }
        importPlain(uri);
    }

    /** Progetto condiviso con i media: estrae clip e audio nei file dell'app e poi lo carica. */
    private void importEmbedded(final Uri uri) {
        final boolean[] cancel = {false};
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        d.setCancelable(true);
        d.setOnCancelListener(di -> cancel[0] = true);
        final Ui.Loading box = new Ui.Loading(this, "Apro il progetto con i media...");
        box.setBackground(round(C_CARD, 20));
        box.setPadding(dp(28), dp(24), dp(28), dp(22));
        d.setContentView(box);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            w.setDimAmount(0.6f);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.78f), WRAP);
        }
        d.show();
        new Thread(() -> {
            try {
                final String id = store.importEmbedded(this, uri, (text, pct) -> {
                    runOnUiThread(() -> box.set(text, pct));
                    return !cancel[0];
                });
                runOnUiThread(() -> {
                    d.dismiss();
                    loadProject(id);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    d.dismiss();
                    if (!cancel[0]) {
                        Ui.infoDialog(this, "Progetto non leggibile", "Non riesco ad aprire questo file"
                                + (e.getMessage() != null ? ": " + e.getMessage() : "."));
                    }
                });
            }
        }).start();
    }

    private void importPlain(Uri uri) {
        try {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) {
                    throw new java.io.IOException("file non leggibile");
                }
                byte[] b = new byte[16384];
                int n;
                while ((n = is.read(b)) > 0) {
                    bo.write(b, 0, n);
                }
            }
            org.json.JSONObject o = new org.json.JSONObject(bo.toString("UTF-8"));
            if (!o.has("pieces") || !o.has("origUri")) {
                throw new IllegalArgumentException("non e' un progetto del Video Editor");
            }
            String id = ProjStore.newId();
            store.write(id, o);
            loadProject(id);
        } catch (Exception e) {
            Ui.infoDialog(this, "Progetto non leggibile", "Non riesco ad aprire questo file"
                    + (e.getMessage() != null ? ": " + e.getMessage() : "."));
        }
    }

    private void loadProject(String id) {
        autoOk = false;   // finche' il caricamento non e' finito non si salva (si rischierebbe di sovrascrivere con dati parziali)
        try {
            org.json.JSONObject o = store.read(id);
            Uri ou = Uri.parse(o.getString("origUri"));
            if (durationOf(ou) <= 0) {
                Ui.infoDialog(this, "Video non trovato", "Il video originale di questo progetto non e' piu' "
                        + "disponibile (spostato o eliminato). Il progetto resta nell'elenco.");
                return;
            }
            org.json.JSONArray pa = o.getJSONArray("pieces");
            for (int i = 0; i < pa.length(); i++) {
                Uri u = Uri.parse(pa.getJSONObject(i).getString("uri"));
                if (!u.equals(ou) && durationOf(u) <= 0) {
                    Ui.infoDialog(this, "Clip non trovata", "Una delle clip di questo progetto ("
                            + pa.getJSONObject(i).optString("name", "") + ") non e' piu' disponibile.");
                    return;
                }
            }
            projectId = id;
            projectTitle = o.optString("title", "Progetto");
            loadVideo(ou);
            if (durMs <= 0) {
                return;
            }
            Snap plain = snap();
            extraRot = o.optInt("extraRot", 0);
            crop = null;
            org.json.JSONArray cja = o.optJSONArray("crop");
            if (cja != null && cja.length() == 4) {
                crop = new float[]{(float) cja.optDouble(0), (float) cja.optDouble(1),
                        (float) cja.optDouble(2), (float) cja.optDouble(3)};
            }
            applyRotation();
            cuts.clear();
            org.json.JSONArray ca = o.optJSONArray("cuts");
            for (int i = 0; ca != null && i < ca.length(); i++) {
                cuts.add(new long[]{ca.getJSONArray(i).getLong(0), ca.getJSONArray(i).getLong(1)});
            }
            markA = o.optLong("markA", -1);
            markB = o.optLong("markB", -1);
            fxItems.clear();
            org.json.JSONArray fa = o.optJSONArray("fx");
            for (int i = 0; fa != null && i < fa.length(); i++) {
                fxItems.add(VideoFx.Item.fromJson(fa.getJSONObject(i)));
            }
            origVol = (float) o.optDouble("origVol", o.optBoolean("keepAudio", true) ? 1.0 : 0.0);
            if (!(origVol >= 0f && origVol <= 3f)) {
                origVol = 1f;
            }
            origVolBar.setProgress(Math.round(origVol * 20));
            keepAudio = origVol > 0.001f;
            dbDown = o.optInt("dbDown", 12);
            dbBar.setProgress(dbDown - 3);
            modeGroup.check(o.optBoolean("mix", false) && keepAudio ? 2002 : 2001);
            String su = o.optString("soundUri", "");
            if (!su.isEmpty()) {
                Uri sUri = Uri.parse(su);
                if (durationOf(sUri) > 0) {
                    loadSound(sUri);
                    long ss = o.optLong("soundStartMs", 0);
                    soundStartMs = ss;
                    soundPrevMs = ss;
                    soundStartBar.setProgress((int) (ss / 100));
                    soundFadeInMs = o.optLong("soundFadeIn", 0);
                    soundFadeOutMs = o.optLong("soundFadeOut", 0);
                    soundFadeCurve = o.optInt("soundFadeCurve", 1);
                    fadeInBar.setProgress((int) (soundFadeInMs / 100));
                    fadeOutBar.setProgress((int) (soundFadeOutMs / 100));
                    styleCurve();
                } else {
                    Toast.makeText(this, "La colonna sonora del progetto non e' piu' disponibile.",
                            Toast.LENGTH_LONG).show();
                }
            }
            stSwitch.setChecked(o.optBoolean("stabOn", false));
            stabRoll = o.optBoolean("stabRoll", true);
            stabAccurate = o.optBoolean("stabAccurate", false);
            Ui.styleChip(this, chRollV, stabRoll);
            Ui.styleChip(this, chAccV, stabAccurate);
            stabPreset = o.optInt("stabPreset", 1);
            stabZoomBar.setProgress(o.optInt("stabZoom", 8) - 2);
            styleStab();
            quality = o.optInt("quality", 0);
            styleQuality();
            if (o.optBoolean("nameEdited", false)) {
                nameEdit.setText(o.optString("outName", ""));
                nameEdited = true;
            }
            projectTitle = o.optString("title", "Progetto");
            setProjectName(projectTitle, videoName);
            // clip aggiunte
            boolean clipSndLost = false;
            pieces.clear();
            for (int i = 0; i < pa.length(); i++) {
                org.json.JSONObject p = pa.getJSONObject(i);
                VideoComposer.Seg sg = new VideoComposer.Seg(Uri.parse(p.getString("uri")),
                        p.getLong("startUs"), p.getLong("endUs"));
                sg.trans = p.optInt("trans", 0);
                sg.tp = VideoComposer.defaults(sg.trans);
                org.json.JSONArray tpa = p.optJSONArray("tp");
                for (int k = 0; tpa != null && k < 4 && k < tpa.length(); k++) {
                    sg.tp[k] = (float) tpa.optDouble(k, sg.tp[k]);
                }
                sg.transUs = p.optLong("transUs", 0);
                sg.speed = (float) p.optDouble("speed", 1.0);
                if (!(sg.speed >= 0.05f && sg.speed <= 20f)) {
                    sg.speed = 1f;
                }
                sg.reverse = p.optBoolean("reverse", false);
                sg.vol = (float) p.optDouble("vol", 1.0);
                sg.mirH = p.optBoolean("mirH", false);
                sg.mirV = p.optBoolean("mirV", false);
                sg.look = p.optInt("look", 0);
                sg.exposure = (float) p.optDouble("exposure", 0);
                sg.rot = ((p.optInt("rot", 0) % 4) + 4) % 4;
                org.json.JSONArray za = p.optJSONArray("zoom");
                if (za != null && za.length() >= 5) {
                    for (int k = 0; k < 5; k++) {
                        sg.zoom[k] = (float) za.optDouble(k, sg.zoom[k]);
                    }
                }
                String sndS = p.optString("snd", "");
                if (!sndS.isEmpty()) {
                    Uri su2 = Uri.parse(sndS);
                    long dd = durationOf(su2);
                    if (dd > 0) {
                        sg.snd = su2;
                        sg.sndDurUs = dd * 1000;
                        sg.sndStartUs = p.optLong("sndStartUs", 0);
                        sg.sndFadeInUs = p.optLong("sndFadeInUs", 0);
                        sg.sndFadeOutUs = p.optLong("sndFadeOutUs", 0);
                        sg.sndCurve = p.optInt("sndCurve", 1);
                        sg.sndMode = Math.max(0, Math.min(2, p.optInt("sndMode", 0)));
                    } else {
                        clipSndLost = true;
                    }
                }
                Piece lp0 = new Piece(sg, p.optString("name", ""));
                lp0.tag = p.optString("tag", "");
                String im0 = p.optString("img", "");
                lp0.img = im0.isEmpty() ? null : im0;
                pieces.add(lp0);
            }
            if (clipSndLost) {
                Toast.makeText(this, "L'audio di una o piu' clip non e' piu' disponibile.", Toast.LENGTH_LONG).show();
            }
            long pos = o.optLong("pos", 0);
            boolean isPlain = pieces.size() == 1 && pieces.get(0).s.uri.equals(origUri)
                    && pieces.get(0).s.startUs == 0 && pieces.get(0).s.endUs == origDurMs * 1000 && pieces.get(0).s.isPlain();
            refreshMarks();
            refreshFx();
            refreshClips();
            if (isPlain) {
                timeline.setPos(pos);
                seekExact(pos);
            } else {
                rebuild(pos, plain);
            }
            updateTexts();
            autoOk = true;
        } catch (Exception e) {
            Ui.infoDialog(this, "Progetto non leggibile", "Non riesco ad aprire questo progetto"
                    + (e.getMessage() != null ? ": " + e.getMessage() : "."));
        }
    }

    // ------------------------------------------------------------------------ clip

    private void pickClip() {
        if (busy || videoUri == null) {
            return;
        }
        chooseKind("Aggiungi nel punto del cursore");
    }

    /** Scelta fra video e immagine, usata sia dal progetto vuoto sia dal pulsante "Aggiungi clip". */
    private void chooseKind(String title) {
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(C_CARD, 20));
        box.setPadding(dp(20), dp(20), dp(20), dp(16));
        box.addView(text(title, 18, R.color.text, true));
        box.addView(text("Che cosa vuoi inserire?", 13, R.color.text_dim, false), lp(MATCH, WRAP, 0, 2));
        box.addView(btn("🎬  Video", C_CARD2, C_ACCENT, v -> {
            d.dismiss();
            if (videoUri == null) {
                pickVideo();
            } else {
                pickVideoClip();
            }
        }), lp(MATCH, dp(52), 0, 14));
        box.addView(btn("🖼  Immagine", C_CARD2, C_ACCENT, v -> {
            d.dismiss();
            pickImage();
        }), lp(MATCH, dp(52), 0, 8));
        box.addView(btn("Annulla", C_CARD2, C_TEXT, v -> d.dismiss()), lp(MATCH, dp(46), 0, 8));
        d.setContentView(box);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            w.setDimAmount(0.6f);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.88f), WRAP);
        }
        d.show();
    }

    private void pickImage() {
        if (busy) {
            return;
        }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(i, REQ_IMG);
        } catch (Exception e) {
            Toast.makeText(this, "Impossibile aprire il selettore di file.", Toast.LENGTH_LONG).show();
        }
    }

    /** Dopo la scelta della foto: quanti secondi deve restare in video. */
    private void imageDialog(final Uri uri) {
        final String nm = queryName(uri);
        final long maxMs = ImageVideo.MAX_SEC * 1000L;
        final long[] sec2 = {imgDurIdx(5000)};      // indice dello slider
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(C_CARD, 20));
        box.setPadding(dp(20), dp(20), dp(20), dp(16));
        box.addView(text("Immagine nel video", 18, R.color.text, true));
        TextView sub = text(nm, 12, R.color.text_dim, false);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        box.addView(sub);
        box.addView(text("Per quanti secondi deve restare visibile?", 13, R.color.text_dim, false), lp(MATCH, WRAP, 0, 14));
        final TextView secT = text("", 26, R.color.accent, true);
        secT.setGravity(Gravity.CENTER);
        box.addView(secT, lp(MATCH, WRAP, 0, 6));
        SeekBar sb = seek(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                sec2[0] = p;
                secT.setText(String.format(Locale.US, "%.1f s", imgDurMs(p) / 1000f));
            }
        });
        sb.setMax(imgDurIdx(ImageVideo.MAX_SEC * 1000L));
        sb.setProgress((int) sec2[0]);
        secT.setText("5.0 s");
        box.addView(sb, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout ends = new LinearLayout(this);
        TextView e1 = text("0.1 s", 11, R.color.text_dim, false);
        TextView e2 = text(ImageVideo.MAX_SEC + " s", 11, R.color.text_dim, false);
        e2.setGravity(Gravity.END);
        ends.addView(e1, new LinearLayout.LayoutParams(0, WRAP, 1f));
        ends.addView(e2, new LinearLayout.LayoutParams(0, WRAP, 1f));
        box.addView(ends, new LinearLayout.LayoutParams(MATCH, WRAP));
        String where = videoUri == null ? "Sara' la prima clip del progetto."
                : "Verra' inserita nel punto del cursore (" + fmt(timeline.pos) + ").";
        box.addView(text(where + " Poi puoi cambiarne la durata da \"Modifica clip\".", 12, R.color.text_dim, false),
                lp(MATCH, WRAP, 0, 12));
        LinearLayout br = new LinearLayout(this);
        br.addView(btn("Annulla", C_CARD2, C_TEXT, v -> d.dismiss()), lp(0, dp(46), 0, 0, 1f));
        br.addView(btn("Inserisci", C_ACCENT, Color.BLACK, v -> {
            d.dismiss();
            addImage(uri, nm, Math.min(maxMs, imgDurMs((int) sec2[0])));
        }), lp(0, dp(46), 6, 0, 1f));
        box.addView(br, lp(MATCH, WRAP, 0, 14));
        d.setContentView(box);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            w.setDimAmount(0.6f);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.92f), WRAP);
        }
        d.show();
    }

    /** Trasforma la foto in una clip video e la mette nel progetto. */
    private void addImage(final Uri uri, final String name, final long useMs) {
        if (busy) {
            return;
        }
        final boolean first = videoUri == null;
        final int[] dim;
        if (!first && origVw > 0 && origVh > 0) {
            dim = ImageVideo.fit(origVw, origVh, 1280);
        } else {
            int[] is = ImageVideo.imageSize(this, uri);
            dim = ImageVideo.fit(is[0], is[1], 1280);
        }
        final android.app.Dialog wait = new android.app.Dialog(this);
        wait.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        Ui.Loading ld = new Ui.Loading(this, "Preparo l'immagine...");
        ld.setBackground(round(C_CARD, 20));
        ld.setPadding(dp(28), dp(24), dp(28), dp(22));
        wait.setContentView(ld);
        wait.setCancelable(false);
        android.view.Window ww = wait.getWindow();
        if (ww != null) {
            ww.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            ww.setDimAmount(0.6f);
            ww.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.78f), WRAP);
        }
        wait.show();
        new Thread(() -> {
            File f = null;
            String err = null;
            try {
                f = ImageVideo.make(this, uri, dim[0], dim[1]);
            } catch (Exception e) {
                err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final File ff = f;
            final String fe = err;
            runOnUiThread(() -> {
                try {
                    wait.dismiss();
                } catch (Exception ignored) {
                }
                if (isFinishing()) {
                    return;
                }
                if (ff == null) {
                    Ui.infoDialog(this, "Immagine non inserita", "Non riesco a trasformare questa immagine in clip"
                            + (fe != null ? ": " + fe : "."));
                    return;
                }
                if (first) {
                    projectId = null;
                    loadVideo(Uri.fromFile(ff), name, uri.toString(), useMs);
                } else if (videoUri != null) {
                    insertPiece(Uri.fromFile(ff), ImageVideo.MAX_SEC * 1000L, name, uri.toString(), useMs);
                }
            });
        }).start();
    }

    private void pickVideoClip() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("video/*");
        try {
            startActivityForResult(i, REQ_CLIP);
        } catch (Exception e) {
            Toast.makeText(this, "Impossibile aprire il selettore di file.", Toast.LENGTH_LONG).show();
        }
    }

    private long durationOf(Uri uri) {
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        try {
            mr.setDataSource(this, uri);
            String d = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return d == null ? 0 : Long.parseLong(d);
        } catch (Exception e) {
            return 0;
        } finally {
            try {
                mr.release();
            } catch (Exception ignored) {
            }
        }
    }

    /** Copia dello stato che dipende dalla durata, per tornare indietro se il montaggio fallisce. */
    private static final class Snap {
        List<Piece> pieces = new ArrayList<>();
        List<long[]> cuts = new ArrayList<>();
        List<VideoFx.Item> fx = new ArrayList<>();
        long markA, markB;
    }

    private Snap snap() {
        Snap sn = new Snap();
        for (Piece pc : pieces) {
            sn.pieces.add(new Piece(pc.s.copy(), pc.name).meta(pc));
        }
        for (long[] c : cuts) {
            sn.cuts.add(c.clone());
        }
        for (VideoFx.Item it : fxItems) {
            sn.fx.add(it.copy());
        }
        sn.markA = markA;
        sn.markB = markB;
        return sn;
    }

    private void restore(Snap sn) {
        pieces.clear();
        pieces.addAll(sn.pieces);
        cuts.clear();
        cuts.addAll(sn.cuts);
        fxItems.clear();
        fxItems.addAll(sn.fx);
        markA = sn.markA;
        markB = sn.markB;
    }

    private long totalUs() {
        long t = 0;
        for (int i = 0; i < pieces.size(); i++) {
            t += VideoComposer.lengthUs(pieces.get(i).s, i == 0);
        }
        return t;
    }

    private void addClip(Uri uri) {
        if (busy || videoUri == null) {
            return;
        }
        long dMs = durationOf(uri);
        if (dMs <= 0) {
            Toast.makeText(this, "Questo video non sembra leggibile dal telefono.", Toast.LENGTH_LONG).show();
            return;
        }
        insertPiece(uri, dMs, queryName(uri), null, dMs);
    }

    /** Inserisce nel punto del cursore una clip (video, oppure immagine gia' trasformata in video) lunga lenMs. */
    private void insertPiece(Uri uri, long dMs, String name, String img, long useMs) {
        if (busy || videoUri == null) {
            return;
        }
        Snap sn = snap();
        long tUs = timeline.pos * 1000;
        long cum = 0;
        int k = pieces.size() - 1;
        long lenK = 0, trK = 0;
        for (int i = 0; i < pieces.size(); i++) {
            VideoComposer.Seg sg = pieces.get(i).s;
            long len = VideoComposer.lengthUs(sg, i == 0);
            if (tUs < cum + len || i == pieces.size() - 1) {
                k = i;
                lenK = len;
                trK = (i > 0 && sg.trans > 0) ? sg.transUs : 0;
                break;
            }
            cum += len;
        }
        Piece pk = pieces.get(k);
        long off = tUs - cum - trK;
        long body = pk.s.bodyUs();
        int at;
        long insAtUs;
        if (!pk.s.isPlain()) {
            // clip modificata (velocita', reverse...): non si divide, si inserisce prima o dopo
            if (off < body / 2) {
                at = k;
                insAtUs = cum;
            } else {
                at = k + 1;
                insAtUs = cum + lenK;
            }
        } else if (off <= 300000) {
            at = k;
            insAtUs = cum;
        } else if (body - off <= 300000) {
            at = k + 1;
            insAtUs = cum + lenK;
        } else {
            VideoComposer.Seg s2 = pk.s.copy();
            s2.startUs = pk.s.startUs + off;
            s2.trans = 0;
            if (pk.s.snd != null) {
                s2.sndStartUs = pk.s.sndStartUs + off;
                s2.sndFadeInUs = 0;
                pk.s.sndFadeOutUs = 0;
            }
            pk.s.endUs = pk.s.startUs + off;
            pieces.add(k + 1, new Piece(s2, pk.name).meta(pk));
            at = k + 1;
            insAtUs = cum + trK + off;
        }
        long lenUs = useMs * 1000;
        Piece np = new Piece(new VideoComposer.Seg(uri, 0, lenUs), name);
        np.img = img;
        pieces.add(at, np);
        remapInsert(insAtUs / 1000, lenUs / 1000);
        rebuild(insAtUs / 1000, sn);
    }

    private void deleteClip(int idx) {
        if (busy || pieces.size() < 2 || idx < 0 || idx >= pieces.size()) {
            return;
        }
        Snap sn = snap();
        long cum = 0;
        for (int i = 0; i < idx; i++) {
            cum += VideoComposer.lengthUs(pieces.get(i).s, i == 0);
        }
        long len = VideoComposer.lengthUs(pieces.get(idx).s, idx == 0);
        pieces.remove(idx);
        if (idx == 0 && !pieces.isEmpty()) {
            // il nuovo primo tratto non ha niente prima: la sua transizione sparisce
            VideoComposer.Seg f = pieces.get(0).s;
            if (f.trans > 0) {
                len += f.transUs;
                f.trans = 0;
            }
        } else if (idx > 0 && idx < pieces.size()) {
            // tratti contigui dello stesso file senza transizione: si riuniscono
            VideoComposer.Seg a = pieces.get(idx - 1).s, b = pieces.get(idx).s;
            if (b.trans == 0 && a.uri.equals(b.uri) && a.endUs == b.startUs && a.isPlain() && b.isPlain()
                    && a.snd == null && b.snd == null) {
                a.endUs = b.endUs;
                pieces.remove(idx);
            }
        }
        remapRemove(cum / 1000, (cum + len) / 1000);
        rebuild(cum / 1000, sn);
    }

    private void setTrans(int idx, int type, long durUs, float[] tp) {
        if (busy || idx <= 0 || idx >= pieces.size()) {
            return;
        }
        Snap sn = snap();
        long cum = 0;
        for (int i = 0; i < idx; i++) {
            cum += VideoComposer.lengthUs(pieces.get(i).s, i == 0);
        }
        VideoComposer.Seg sg = pieces.get(idx).s;
        long oldT = sg.trans > 0 ? sg.transUs : 0;
        long newT = type > 0 ? durUs : 0;
        sg.trans = type;
        sg.transUs = newT;
        sg.tp = type > 0 ? tp.clone() : new float[4];
        if (newT > oldT) {
            remapInsert((cum + oldT) / 1000, (newT - oldT) / 1000);
        } else if (newT < oldT) {
            remapRemove((cum + newT) / 1000, (cum + oldT) / 1000);
        }
        VideoComposer.Seg old = sn.pieces.get(idx).s;
        if (newT == oldT && sg.trans == old.trans && java.util.Arrays.equals(sg.tp, old.tp)) {
            return;
        }
        rebuild(cum / 1000, sn);
    }

    /** Inserisce len ms nel punto t: tagli, selezione ed effetti dopo t slittano. */
    private void remapInsert(long t, long len) {
        long oldDur = durMs;
        List<long[]> nc = new ArrayList<>();
        for (long[] c : cuts) {
            if (c[0] >= t) {
                nc.add(new long[]{c[0] + len, c[1] + len});
            } else if (c[1] > t) {
                nc.add(new long[]{c[0], t});
                nc.add(new long[]{t + len, c[1] + len});
            } else {
                nc.add(c);
            }
        }
        cuts.clear();
        cuts.addAll(nc);
        if (markA >= t) {
            markA += len;
        }
        if (markB >= t) {
            markB += len;
        }
        long newDur = totalUs() / 1000;
        for (VideoFx.Item it : fxItems) {
            boolean toEnd = it.endUs >= oldDur * 1000;
            if (it.startUs >= t * 1000) {
                it.startUs += len * 1000;
                it.endUs += len * 1000;
            } else if (it.endUs > t * 1000) {
                it.endUs += len * 1000;
            }
            if (toEnd) {
                it.endUs = newDur * 1000 + 1000;
            }
        }
    }

    /** Toglie l'intervallo [a,b) ms: il video si ricompatta, i tempi successivi tornano indietro. */
    private void remapRemove(long a, long b) {
        long oldDur = durMs;
        long l = b - a;
        List<long[]> nc = new ArrayList<>();
        for (long[] c : cuts) {
            long x = mapRem(c[0], a, b, l), y = mapRem(c[1], a, b, l);
            if (y - x > 0) {
                nc.add(new long[]{x, y});
            }
        }
        cuts.clear();
        cuts.addAll(nc);
        if (markA >= 0) {
            markA = mapRem(markA, a, b, l);
        }
        if (markB >= 0) {
            markB = mapRem(markB, a, b, l);
        }
        if (markA >= 0 && markB >= 0 && markB <= markA) {
            markA = markB = -1;
        }
        long newDur = totalUs() / 1000;
        for (java.util.Iterator<VideoFx.Item> iter = fxItems.iterator(); iter.hasNext(); ) {
            VideoFx.Item it = iter.next();
            boolean toEnd = it.endUs >= oldDur * 1000;
            long x = mapRem(it.startUs / 1000, a, b, l) * 1000 + it.startUs % 1000;
            long y = mapRem(it.endUs / 1000, a, b, l) * 1000 + it.endUs % 1000;
            if (toEnd) {
                y = newDur * 1000 + 1000;
            }
            if (y - x < 1000 && it.endUs > it.startUs) {
                iter.remove();
                continue;
            }
            it.startUs = x;
            it.endUs = y;
        }
    }

    private static long scaleT(long x, long a, long oldLen, long newLen) {
        if (x <= a) {
            return x;
        }
        if (x >= a + oldLen) {
            return x + (newLen - oldLen);
        }
        return a + Math.round((x - a) * (double) newLen / oldLen);
    }

    /**
     * Una clip che inizia a 'a' (us) cambia durata da oldLen a newLen: tagli, segni, effetti e testi
     * dentro la clip si riscalano in proporzione, quelli dopo scorrono della differenza.
     */
    private void remapScale(long a, long oldLen, long newLen) {
        if (oldLen <= 0 || newLen <= 0) {
            return;
        }
        remapMapped(x -> scaleT(x, a, oldLen, newLen));
    }

    /** Come remapScale, con una funzione qualsiasi che porta un istante vecchio (us) in quello nuovo. */
    private void remapMapped(java.util.function.LongUnaryOperator m) {
        remapMapped(m, m);
    }

    /** mE e' usato per gli istanti di fine (un tratto che finisce dove finisce una clip resta con quella clip). */
    private void remapMapped(java.util.function.LongUnaryOperator m, java.util.function.LongUnaryOperator mE) {
        long oldDur = durMs;
        List<long[]> nc = new ArrayList<>();
        for (long[] c : cuts) {
            long x = m.applyAsLong(c[0] * 1000) / 1000;
            long y = mE.applyAsLong(c[1] * 1000) / 1000;
            if (y > x) {
                nc.add(new long[]{x, y});
            }
        }
        cuts.clear();
        cuts.addAll(nc);
        if (markA >= 0) {
            markA = m.applyAsLong(markA * 1000) / 1000;
        }
        if (markB >= 0) {
            markB = mE.applyAsLong(markB * 1000) / 1000;
        }
        if (markA >= 0 && markB >= 0 && markB <= markA) {
            markA = markB = -1;
        }
        long newDur = totalUs() / 1000;
        for (VideoFx.Item it : fxItems) {
            boolean toEnd = it.endUs >= oldDur * 1000;
            long x = m.applyAsLong(it.startUs);
            long y = mE.applyAsLong(it.endUs);
            if (toEnd) {
                y = newDur * 1000 + 1000;
            } else if (y - x < 100000 && it.endUs - it.startUs >= 100000) {
                y = x + 100000;
            }
            it.startUs = x;
            it.endUs = y;
        }
    }

    private static long mapRem(long x, long a, long b, long l) {
        return x <= a ? x : x >= b ? x - l : a;
    }

    /** Ricostruisce il video montato (o torna all'originale) e aggiorna anteprima e timeline. */
    private void rebuild(final long seekMs, final Snap undo) {
        scheduleAutoSave();
        final int gen = ++rebuildGen;
        boolean plain = pieces.size() == 1 && pieces.get(0).s.uri.equals(origUri)
                && pieces.get(0).s.startUs == 0 && pieces.get(0).s.endUs == origDurMs * 1000 && pieces.get(0).s.isPlain();
        soundPause();
        videoView.pause();
        playBtn.setText("▶");
        if (plain) {
            applyVideo(origUri, origDurMs, seekMs);
            return;
        }
        final List<VideoComposer.Seg> segs = new ArrayList<>();
        for (Piece pc : pieces) {
            segs.add(pc.s.copy());
        }
        busy = true;
        exportBtn.setEnabled(false);
        status.setText("");
        setEditLoading(true, "Montaggio delle clip...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                File out = new File(getCacheDir(), "clips_" + (++compSeq) + ".mp4");
                try {
                    int[] wh = VideoComposer.fitSize(origVw, origVh, PROXY_SIDE);
                    VideoComposer.composeCached(VideoEditorActivity.this, segs, out, getCacheDir(), wh[0], wh[1],
                            Math.max(1500000, wh[0] * wh[1] * 4), new VideoProcessor.Progress() {
                                @Override
                                public void onProgress(final String stage, final int pct) {
                                    runOnUiThread(() -> {
                                        if (gen == rebuildGen) {
                                            setEditLoading(true, stage, pct);
                                        }
                                    });
                                }
                            });
                    final long d = durationOf(Uri.fromFile(out));
                    runOnUiThread(() -> {
                        busy = false;
                        exportBtn.setEnabled(true);
                        setEditLoading(false, null);
                        if (gen != rebuildGen || d <= 0) {
                            //noinspection ResultOfMethodCallIgnored
                            out.delete();
                            if (gen == rebuildGen) {
                                restore(undo);
                                status.setText("Montaggio non riuscito: il video prodotto non e' leggibile.");
                                Toast.makeText(VideoEditorActivity.this, "Montaggio non riuscito: il video "
                                        + "prodotto non e' leggibile.", Toast.LENGTH_LONG).show();
                                rebuildPlain();
                            }
                            return;
                        }
                        if (compFile != null) {
                            //noinspection ResultOfMethodCallIgnored
                            compFile.delete();
                        }
                        compFile = out;
                        status.setText(VideoComposer.lastStats);
                        applyVideo(Uri.fromFile(out), d, seekMs);
                    });
                } catch (final Throwable t) {
                    //noinspection ResultOfMethodCallIgnored
                    out.delete();
                    runOnUiThread(() -> {
                        busy = false;
                        exportBtn.setEnabled(true);
                        setEditLoading(false, null);
                        if (gen == rebuildGen) {
                            restore(undo);
                            String m = t.getMessage();
                            status.setText("Montaggio non riuscito" + (m != null && !m.isEmpty() ? ": " + m : "")
                                    + ". Il video e' rimasto com'era.");
                            Toast.makeText(VideoEditorActivity.this, status.getText(), Toast.LENGTH_LONG).show();
                            rebuildPlain();
                        }
                    });
                }
            }
        }).start();
    }

    /** Dopo un errore: ripristina la vista sul video che c'era prima (gia' presente su disco). */
    /** Caricamento durante la modifica: cerchio sopra l'anteprima e "Caricamento..." nella timeline. */
    private void setEditLoading(boolean on, String msg) {
        setEditLoading(on, msg, -1);
    }

    private void setEditLoading(boolean on, String msg, int pct) {
        if (editLoadBox == null) {
            return;
        }
        editLoadBox.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on && msg != null) {
            editLoadBox.set(msg, pct);
        }
        timeline.setLoading(on);
    }

    private void rebuildPlain() {
        scheduleAutoSave();
        refreshMarks();
        refreshFx();
        refreshClips();
    }

    private void applyVideo(Uri uri, long newDurMs, long seekMs) {
        videoUri = uri;
        durMs = Math.max(1, newDurMs);
        baseVw = origVw;
        baseVh = origVh;
        applyRotation();
        timeline.setDuration(durMs);
        long sp = Math.max(0, Math.min(durMs - 1, seekMs));
        timeline.setPos(sp);
        videoView.setDisplaySize(dispVw, dispVh);
        videoView.setVideoURI(uri);
        videoView.seekTo((int) Math.max(1, sp));
        overlay.setPos(sp);
        timeline.loadThumbs(this, uri);
        refreshMarks();
        refreshFx();
        refreshClips();
        updateTexts();
        final Uri du = uri;
        new Thread(() -> {
            final String[] d = describe(du);
            runOnUiThread(() -> {
                if (du.equals(videoUri)) {
                    showInfo(1, d);
                }
            });
        }).start();
    }

    private void refreshClips() {
        if (clipList == null) {
            return;
        }
        clipList.removeAllViews();
        clipCards.clear();
        List<Long> joins = new ArrayList<>();
        long cum = 0;
        for (int i = 0; i < pieces.size(); i++) {
            final int idx = i;
            final Piece pc = pieces.get(i);
            VideoComposer.Seg sg = pc.s;
            long len = VideoComposer.lengthUs(sg, i == 0);
            long tr = (i > 0 && sg.trans > 0) ? sg.transUs : 0;
            if (i > 0) {
                joins.add(cum / 1000);
                LinearLayout jr = new LinearLayout(this);
                jr.setGravity(Gravity.CENTER_VERTICAL);
                jr.setPadding(dp(12), dp(2), dp(4), dp(2));
                String jt = "↔  Transizione: " + VideoComposer.TRANS_NAMES[sg.trans]
                        + (sg.trans > 0 ? String.format(Locale.US, " · %.1f s", sg.transUs / 1e6) : "");
                jr.addView(text(jt, 13, R.color.accent, false), new LinearLayout.LayoutParams(0, WRAP, 1f));
                jr.addView(btn("✎", C_BTN_ON_CARD, C_ACCENT, v -> transDialog(idx)),
                        new LinearLayout.LayoutParams(dp(Ui.ICON_W), dp(Ui.ICON_H)));
                clipList.addView(jr, lp(MATCH, WRAP, 0, 4));
            }
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(round(C_CARD2, 12));
            row.setPadding(dp(12), dp(8), dp(4), dp(8));
            View curBar = new View(this);
            curBar.setBackground(round(C_ACCENT, 2));
            curBar.setVisibility(View.INVISIBLE);
            row.addView(curBar, lp(dp(4), dp(30), 0, 0));
            TextView ic = text(pc.isImage() ? "🖼" : "🎞", 18, R.color.accent, true);
            ic.setGravity(Gravity.CENTER);
            row.addView(ic, new LinearLayout.LayoutParams(dp(30), WRAP));
            LinearLayout tx = new LinearLayout(this);
            tx.setOrientation(LinearLayout.VERTICAL);
            String kind = pc.isImage() ? "Immagine" : (sg.uri.equals(origUri) ? "Video" : "Clip");
            TextView nm = text(!pc.tag.isEmpty() ? pc.tag : kind + " · " + pc.name, 14,
                    R.color.text, true);
            nm.setSingleLine(true);
            nm.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            tx.addView(nm);
            tx.addView(text(fmt((cum + tr) / 1000) + " → " + fmt((cum + len) / 1000) + "  ("
                    + fmt(sg.bodyUs() / 1000) + ")", 12, R.color.text_dim, false));
            if (!sg.isPlain() || sg.snd != null) {
                TextView sm = text(clipSummary(sg), 12, R.color.accent, false);
                tx.addView(sm);
            }
            row.addView(tx, lp(0, WRAP, 8, 0, 1f));
            Button infoB = btn("i", C_BTN_ON_CARD, C_ACCENT, v -> showClipInfo(pc));
            infoB.setPadding(0, 0, 0, 0);
            row.addView(infoB, lp(dp(Ui.ICON_W), dp(Ui.ICON_H), 0, 0));
            if (pieces.size() > 1) {
                Button delB = btn("✕", C_BTN_ON_CARD, C_DANGER, v -> deleteClip(idx));
                delB.setPadding(0, 0, 0, 0);
                row.addView(delB, lp(dp(Ui.ICON_W), dp(Ui.ICON_H), 6, 0));
            }
            final long seekTo = cum / 1000;
            row.setClickable(true);
            row.setOnClickListener(v -> {
                if (videoUri == null) {
                    return;
                }
                seekExact(seekTo);
                timeline.setPos(seekTo);
                if (overlay != null) {
                    overlay.setPos(seekTo);
                }
                updateTexts();
            });
            DragCard cardc = new DragCard(this, idx);
            clipCards.add(cardc);
            cardc.bar = curBar;
            cardc.setOrientation(LinearLayout.VERTICAL);
            cardc.setClickable(true);
            cardc.setBackground(round(C_CARD2, 12));
            row.setBackground(null);
            cardc.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
            Button editB = btn("✎  Modifica clip", C_BTN_ON_CARD, C_ACCENT, v -> clipDialog(idx));
            editB.setTextSize(13);
            LinearLayout.LayoutParams elp = lp(MATCH, dp(Ui.H_CHIP), 0, 0);
            elp.setMargins(dp(12), 0, dp(12), dp(12));
            cardc.addView(editB, elp);
            clipList.addView(cardc, lp(MATCH, WRAP, 0, 4));
            cum += len;
        }
        timeline.setJoins(joins);
        updateCurrentClip(true);
    }

    private static final int C_CUR = 0xFF22404A;
    private int curClip = -1;

    private GradientDrawable clipBg(int j) {
        return round(j == curClip ? C_CUR : C_CARD2, 12);
    }

    /** Segna nell'elenco la clip su cui si trova il cursore (barretta ciano + sfondo appena colorato). */
    private void updateCurrentClip(boolean force) {
        if (timeline == null || clipCards.isEmpty() || pieces.isEmpty()) {
            return;
        }
        long pos = timeline.pos * 1000, cum = 0;
        int cur = 0;
        for (int i = 0; i < pieces.size(); i++) {
            if (pos >= cum) {
                cur = i;
            }
            cum += VideoComposer.lengthUs(pieces.get(i).s, i == 0);
        }
        if (cur == curClip && !force) {
            return;
        }
        curClip = cur;
        if (dragActive) {
            return;
        }
        for (int j = 0; j < clipCards.size(); j++) {
            DragCard c = clipCards.get(j);
            c.setBackground(clipBg(j));
            if (c.bar != null) {
                c.bar.setVisibility(j == cur ? View.VISIBLE : View.INVISIBLE);
            }
        }
    }

    // ---- spostamento delle clip con pressione prolungata + trascinamento ----
    private final List<DragCard> clipCards = new ArrayList<>();
    private boolean dragActive = false;

    private GradientDrawable outlined(int fill, int stroke) {
        GradientDrawable g = round(fill, 12);
        g.setStroke(dp(2), stroke);
        return g;
    }

    private void resetClipStyles() {
        for (int j = 0; j < clipCards.size(); j++) {
            DragCard c = clipCards.get(j);
            c.setBackground(clipBg(j));
            c.setScaleX(1f);
            c.setScaleY(1f);
            c.setTranslationY(0f);
            c.setTranslationZ(0f);
            c.setAlpha(1f);
        }
    }

    /** Scheda di una clip: dopo 2 s di pressione la seleziona e permette di trascinarla su un'altra posizione. */
    private final class DragCard extends LinearLayout {
        final int idx;
        View bar;
        float downX, downRawY, lastRawY;
        boolean armed, active;
        int scrollAtDown, target;
        ScrollView sv;
        final Handler h = new Handler(Looper.getMainLooper());
        final Runnable arm = this::startDrag;
        final Runnable auto = new Runnable() {
            @Override
            public void run() {
                if (!active) {
                    return;
                }
                autoScroll();
                h.postDelayed(this, 16);
            }
        };

        DragCard(android.content.Context c, int idx) {
            super(c);
            this.idx = idx;
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (!busy && !dragActive && pieces.size() > 1) {
                        downX = ev.getX();
                        downRawY = lastRawY = ev.getRawY();
                        armed = true;
                        h.postDelayed(arm, 550);
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (active) {
                        lastRawY = ev.getRawY();
                        updateDrag();
                        return true;
                    }
                    if (armed) {
                        float slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
                        if (Math.abs(ev.getRawY() - downRawY) > slop || Math.abs(ev.getX() - downX) > slop) {
                            disarm();
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (active) {
                        finishDrag(ev.getActionMasked() == MotionEvent.ACTION_UP);
                        return true;
                    }
                    disarm();
                    break;
                default:
                    break;
            }
            return super.dispatchTouchEvent(ev);
        }

        private void buzz(int ms) {
            try {
                android.os.Vibrator v = (android.os.Vibrator) getContext().getSystemService(VIBRATOR_SERVICE);
                if (v != null && v.hasVibrator()) {
                    v.vibrate(android.os.VibrationEffect.createOneShot(ms,
                            android.os.VibrationEffect.DEFAULT_AMPLITUDE));
                    return;
                }
            } catch (Exception ignored) {
            }
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS,
                    android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        }

        private void disarm() {
            armed = false;
            h.removeCallbacks(arm);
        }

        private void startDrag() {
            if (!armed || busy) {
                return;
            }
            armed = false;
            active = true;
            dragActive = true;
            target = idx;
            // i figli (pulsanti, riga) non devono ricevere il click del rilascio
            long now = android.os.SystemClock.uptimeMillis();
            MotionEvent c = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, downX, 0f, 0);
            super.dispatchTouchEvent(c);
            c.recycle();
            android.view.ViewParent p = getParent();
            while (p instanceof ViewGroup) {
                ((ViewGroup) p).setClipChildren(false);
                if (p instanceof ScrollView) {
                    sv = (ScrollView) p;
                    break;
                }
                p = p.getParent();
            }
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            if (sv != null) {
                scrollAtDown = sv.getScrollY();
            }
            buzz(45);
            setBackground(outlined(C_CARD2, C_ACCENT));
            setScaleX(1.03f);
            setScaleY(1.03f);
            setTranslationZ(dp(12));
            for (DragCard o : clipCards) {
                if (o != this) {
                    o.setAlpha(0.75f);
                }
            }
            Toast.makeText(getContext(), "Clip selezionata: rilasciala prima della clip dove vuoi inserirla", Toast.LENGTH_SHORT).show();
            h.post(auto);
        }

        private void autoScroll() {
            if (sv != null) {
                int[] loc = new int[2];
                sv.getLocationOnScreen(loc);
                int top = loc[1], bottom = loc[1] + sv.getHeight(), edge = dp(90);
                int step = 0;
                if (lastRawY < top + edge) {
                    step = -(int) (dp(16) * Math.min(1f, (top + edge - lastRawY) / edge));
                } else if (lastRawY > bottom - edge) {
                    step = (int) (dp(16) * Math.min(1f, (lastRawY - (bottom - edge)) / edge));
                }
                if (step != 0) {
                    sv.scrollBy(0, step);
                }
            }
            updateDrag();
        }

        private void updateDrag() {
            float dy = lastRawY - downRawY + (sv != null ? sv.getScrollY() - scrollAtDown : 0);
            setTranslationY(dy);
            float mid = getTop() + getHeight() / 2f + dy;
            int best = idx;
            float bd = Float.MAX_VALUE;
            for (int j = 0; j < clipCards.size(); j++) {
                DragCard o = clipCards.get(j);
                float d = Math.abs(o.getTop() + o.getHeight() / 2f - mid);
                if (d < bd) {
                    bd = d;
                    best = j;
                }
            }
            if (best != target) {
                target = best;
                for (int j = 0; j < clipCards.size(); j++) {
                    DragCard o = clipCards.get(j);
                    if (o != this) {
                        o.setBackground(j == target ? outlined(0xFF2F3A47, C_ACCENT) : clipBg(j));
                    }
                }
                buzz(15);
            }
        }

        private void finishDrag(boolean drop) {
            active = false;
            h.removeCallbacks(auto);
            dragActive = false;
            final int from = idx, to = target;
            resetClipStyles();
            // inserimento PRIMA della clip su cui si rilascia: le successive scorrono in avanti
            int dest = from < to ? to - 1 : to;
            if (drop && dest != from) {
                moveClip(from, dest);
            }
        }
    }

    /** Sposta la clip from nella posizione to. Le transizioni restano sulle giunzioni (nessuna va persa),
     *  mentre tagli, marcatori, testi ed effetti seguono la clip a cui appartengono. */
    private void moveClip(int from, int to) {
        if (busy || from == to || from < 0 || to < 0 || from >= pieces.size() || to >= pieces.size()) {
            return;
        }
        Snap sn = snap();
        final int n = pieces.size();
        List<Piece> old = new ArrayList<>(pieces);
        final long[] os = new long[n], ol = new long[n];
        int[] ty = new int[n];
        long[] tu = new long[n];
        float[][] tpp = new float[n][];
        long c = 0;
        for (int i = 0; i < n; i++) {
            VideoComposer.Seg s = old.get(i).s;
            ol[i] = VideoComposer.lengthUs(s, i == 0);
            os[i] = c;
            c += ol[i];
            ty[i] = s.trans;
            tu[i] = s.transUs;
            tpp[i] = s.tp == null ? new float[4] : s.tp.clone();
        }
        final long oldTotal = c;
        Piece mv = pieces.remove(from);
        pieces.add(to, mv);
        for (int j = 0; j < n; j++) {
            VideoComposer.Seg s = pieces.get(j).s;
            if (j == 0) {
                s.trans = 0;
                s.transUs = 0;
                s.tp = new float[4];
            } else {
                s.trans = ty[j];
                s.transUs = tu[j];
                s.tp = tpp[j].clone();
            }
        }
        final long[] ns = new long[n], nl = new long[n];
        c = 0;
        for (int j = 0; j < n; j++) {
            nl[j] = VideoComposer.lengthUs(pieces.get(j).s, j == 0);
            ns[j] = c;
            c += nl[j];
        }
        final long newTotal = c;
        final int[] ni = new int[n];
        for (int i = 0; i < n; i++) {
            ni[i] = i == from ? to : (from < to && i > from && i <= to) ? i - 1
                    : (from > to && i >= to && i < from) ? i + 1 : i;
        }
        java.util.function.LongBinaryOperator map = (x, isEnd) -> {
            if (x < 0) {
                return x;
            }
            if (x > oldTotal || (x == oldTotal && isEnd == 0)) {
                return newTotal + (x - oldTotal);
            }
            for (int i = 0; i < n; i++) {
                boolean in = isEnd == 1 ? (x > os[i] && x <= os[i] + ol[i]) : (x >= os[i] && x < os[i] + ol[i]);
                if (in || (i == 0 && isEnd == 1 && x == 0)) {
                    int k = ni[i];
                    long off = x - os[i];
                    long r = ol[i] > 0 ? off * nl[k] / ol[i] : 0;
                    return ns[k] + r;
                }
            }
            return x;
        };
        remapMapped(x -> map.applyAsLong(x, 0), x -> map.applyAsLong(x, 1));
        rebuild(ns[to] / 1000, sn);
    }

    /** Popup con le informazioni del file di una clip, in forma di tabella. */
    private void showClipInfo(Piece pc) {
        Uri u = pc.s.uri;
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"#File", null});
        rows.add(new String[]{"Nome", queryName(u)});
        String path = null, rel = null, mime = null;
        long size = -1, mod = 0;
        try (Cursor c = getContentResolver().query(u, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.SIZE);
                if (i >= 0 && !c.isNull(i)) {
                    size = c.getLong(i);
                }
                i = c.getColumnIndex("_data");
                if (i >= 0 && !c.isNull(i)) {
                    path = c.getString(i);
                }
                i = c.getColumnIndex("relative_path");
                if (i >= 0 && !c.isNull(i)) {
                    rel = c.getString(i);
                }
                i = c.getColumnIndex("mime_type");
                if (i >= 0 && !c.isNull(i)) {
                    mime = c.getString(i);
                }
                i = c.getColumnIndex("date_modified");
                if (i >= 0 && !c.isNull(i)) {
                    mod = c.getLong(i) * 1000;
                }
            }
        } catch (Exception ignored) {
        }
        if (path == null && "file".equals(u.getScheme())) {
            path = u.getPath();
        }
        if (path == null && rel != null) {
            path = rel + queryName(u);
        }
        rows.add(new String[]{"Percorso", path != null ? path : u.toString()});
        if (size < 0) {
            try (android.content.res.AssetFileDescriptor afd = getContentResolver().openAssetFileDescriptor(u, "r")) {
                if (afd != null) {
                    size = afd.getLength();
                }
            } catch (Exception ignored) {
            }
        }
        if (size >= 0) {
            rows.add(new String[]{"Dimensione", humanSize(size)});
        }
        if (mime == null) {
            mime = getContentResolver().getType(u);
        }
        if (mime != null) {
            rows.add(new String[]{"Tipo", mime});
        }
        if (mod > 0) {
            rows.add(new String[]{"Modificato", new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ITALY)
                    .format(new java.util.Date(mod))});
        }
        rows.add(new String[]{"#Video", null});
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        try {
            mr.setDataSource(this, u);
            String w = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String h = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            String rot = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            String dur = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            String br = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
            String date = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE);
            if (w != null && h != null) {
                int rr = rot == null ? 0 : Integer.parseInt(rot);
                rows.add(new String[]{"Risoluzione", (rr % 180 == 0 ? w + " x " + h : h + " x " + w)
                        + (rr != 0 ? " (ruotato di " + rr + "°)" : "")});
            }
            if (dur != null) {
                rows.add(new String[]{"Durata del file", fmt(Long.parseLong(dur))});
            }
            if (br != null) {
                rows.add(new String[]{"Bitrate totale",
                        String.format(Locale.US, "%.1f Mb/s", Long.parseLong(br) / 1e6)});
            }
            if (date != null) {
                rows.add(new String[]{"Data di ripresa", date});
            }
        } catch (Exception ignored) {
        } finally {
            try {
                mr.release();
            } catch (Exception ignored) {
            }
        }
        List<String[]> audioRows = new ArrayList<>();
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(this, u, null);
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m == null) {
                    continue;
                }
                if (m.startsWith("video/")) {
                    rows.add(new String[]{"Codec", m.substring(6)});
                    if (f.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        String fr;
                        try {
                            fr = Math.round(f.getFloat(MediaFormat.KEY_FRAME_RATE)) + " fps";
                        } catch (Exception e1) {
                            fr = f.getInteger(MediaFormat.KEY_FRAME_RATE) + " fps";
                        }
                        rows.add(new String[]{"Fotogrammi", fr});
                    }
                } else if (m.startsWith("audio/")) {
                    audioRows.add(new String[]{"Codec", m.substring(6)});
                    if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        audioRows.add(new String[]{"Frequenza", f.getInteger(MediaFormat.KEY_SAMPLE_RATE) + " Hz"});
                    }
                    if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        int ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                        audioRows.add(new String[]{"Canali", ch == 1 ? "mono" : ch == 2 ? "stereo" : ch + " canali"});
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            ex.release();
        }
        rows.add(new String[]{"#Audio", null});
        if (audioRows.isEmpty()) {
            rows.add(new String[]{"Traccia audio", "assente"});
        } else {
            rows.addAll(audioRows);
        }
        rows.add(new String[]{"#Nel montaggio", null});
        rows.add(new String[]{"Parte usata", fmt(pc.s.startUs / 1000) + " → " + fmt(pc.s.endUs / 1000)});
        rows.add(new String[]{"Durata usata", fmt((pc.s.endUs - pc.s.startUs) / 1000)});
        rows.add(new String[]{"Ruolo", pc.s.uri.equals(origUri) ? "video principale" : "clip aggiunta"});

        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(C_CARD, 20));
        box.setPadding(dp(18), dp(18), dp(18), dp(16));
        TextView ttl = text(!pc.tag.isEmpty() ? pc.tag : pc.name, 17, R.color.text, true);
        ttl.setSingleLine(true);
        ttl.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        box.addView(ttl);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        LinearLayout tbl = new LinearLayout(this);
        tbl.setOrientation(LinearLayout.VERTICAL);
        sv.addView(tbl, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout cur = null;
        for (String[] r : rows) {
            if (r[1] == null) {
                TextView hd = text(r[0].substring(1), 12, R.color.accent, true);
                hd.setPadding(dp(4), dp(14), 0, dp(6));
                tbl.addView(hd);
                cur = new LinearLayout(this);
                cur.setOrientation(LinearLayout.VERTICAL);
                cur.setBackground(round(C_CARD2, 12));
                cur.setPadding(dp(14), dp(8), dp(14), dp(8));
                tbl.addView(cur, new LinearLayout.LayoutParams(MATCH, WRAP));
                continue;
            }
            LinearLayout row = new LinearLayout(this);
            row.setPadding(0, dp(5), 0, dp(5));
            TextView k = text(r[0], 13, R.color.text_dim, false);
            TextView v = text(r[1], 13, R.color.text, false);
            v.setGravity(Gravity.END);
            row.addView(k, new LinearLayout.LayoutParams(0, WRAP, 0.8f));
            row.addView(v, new LinearLayout.LayoutParams(0, WRAP, 1.4f));
            cur.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        box.addView(sv, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        box.addView(btn("Chiudi", C_ACCENT, 0xFF000000, v -> d.dismiss()), lp(MATCH, dp(46), 0, 14));
        d.setContentView(box);
        android.view.Window win = d.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            win.setDimAmount(0.6f);
            win.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.92f),
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.85f));
        }
        d.show();
    }

    private static String humanSize(long b) {
        if (b < 1024) {
            return b + " B";
        }
        double kb = b / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.US, "%.0f KB", kb);
        }
        double mb = kb / 1024;
        return mb < 1024 ? String.format(Locale.US, "%.1f MB", mb) : String.format(Locale.US, "%.2f GB", mb / 1024);
    }

    private static String speedLabel(float v) {
        return "×" + (v == Math.round(v) ? String.valueOf(Math.round(v)) : String.format(Locale.US, "%.2f", v)
                .replaceAll("0+$", "").replaceAll("\\.$", ""));
    }

    private static String clipSummary(VideoComposer.Seg sg) {
        StringBuilder sb = new StringBuilder();
        if (sg.speed != 1f) {
            sb.append("Velocita' ").append(speedLabel(sg.speed));
        }
        if (sg.reverse) {
            sb.append(sb.length() > 0 ? " · " : "").append("Reverse");
        }
        if (sg.look != 0) {
            sb.append(sb.length() > 0 ? " · " : "").append(VideoComposer.LOOK_NAMES[sg.look]);
        }
        if (sg.exposure != 0f) {
            sb.append(sb.length() > 0 ? " · " : "").append(String.format(Locale.US, "Esposizione %+.1f EV",
                    sg.exposure));
        }
        if (sg.zoomOn()) {
            sb.append(sb.length() > 0 ? " · " : "").append(String.format(Locale.US, "Zoom %.1f→%.1f×",
                    sg.zoom[0], sg.zoom[1]));
        }
        if (sg.rot != 0) {
            sb.append(sb.length() > 0 ? " · " : "").append("Ruota ").append(sg.rot * 90).append("°");
        }
        if (sg.mirH || sg.mirV) {
            sb.append(sb.length() > 0 ? " · " : "").append("Specchio");
        }
        if (sg.vol != 1f) {
            sb.append(sb.length() > 0 ? " · " : "").append(sg.vol == 0f ? "Muto"
                    : "Volume " + Math.round(sg.vol * 100) + "%");
        }
        if (sg.snd != null) {
            sb.append(sb.length() > 0 ? " · " : "").append("♪ Colonna sonora");
        }
        return sb.toString();
    }

    /** Tasto-opzione dentro una sezione scura: sfondo piu' chiaro cosi' si riconosce come tasto. */
    /** Riga con etichetta a sinistra e interruttore on/off a destra. */
    private Switch switchRow(LinearLayout parent, String label, java.util.function.Consumer<Boolean> cb,
                             final boolean[] sync) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(text(label, 14, R.color.text, false), new LinearLayout.LayoutParams(0, WRAP, 1f));
        Switch sw = new Switch(this);
        sw.setOnCheckedChangeListener((b, on) -> {
            if (!sync[0]) {
                cb.accept(on);
            }
        });
        r.addView(sw);
        parent.addView(r, lp(MATCH, dp(44), 0, 2));
        return sw;
    }

    private TextView optChip(String label) {
        TextView t = Ui.chip(this, label);
        t.setTextSize(13);
        t.setPadding(dp(4), 0, dp(4), 0);
        styleOpt(t, false);
        return t;
    }

    private void styleOpt(TextView t, boolean on) {
        if (t == null) {
            return;
        }
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF),
                round(on ? C_ACCENT : C_BTN_ON_CARD, 12), null));
        t.setTextColor(on ? Color.BLACK : C_TEXT);
    }

    private LinearLayout section(LinearLayout parent, String title) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.setBackground(round(C_CARD2, 14));
        sec.setPadding(dp(14), dp(12), dp(14), dp(14));
        TextView h = text(title, 14, R.color.text, true);
        h.setPadding(0, 0, 0, dp(6));
        sec.addView(h);
        parent.addView(sec, lp(MATCH, WRAP, 0, 10));
        return sec;
    }

    /** 0.1-1 a passi di 0.05, 1-3 a passi di 0.1, 3-10 a passi di 0.5. */
    /** Durata delle immagini: 0.1-5 s a passi di 0.1, poi a passi di 0.5 s. */
    private static long imgDurMs(int p) {
        return p < 50 ? (p + 1) * 100L : 5000L + (p - 49) * 500L;
    }

    private static int imgDurIdx(long ms) {
        return ms <= 5000 ? (int) Math.max(0, ms / 100 - 1) : (int) (49 + (ms - 5000) / 500);
    }

    private static final float[] SPEEDS = buildSpeeds();

    private static float[] buildSpeeds() {
        List<Float> l = new ArrayList<>();
        for (int i = 2; i < 20; i++) {
            l.add(i * 5 / 100f);
        }
        for (int i = 10; i < 30; i++) {
            l.add(i / 10f);
        }
        for (int i = 6; i <= 20; i++) {
            l.add(i / 2f);
        }
        float[] a = new float[l.size()];
        for (int i = 0; i < a.length; i++) {
            a[i] = l.get(i);
        }
        return a;
    }

    /** Popup per modificare una clip: velocita', reverse, aspetto, specchio e volume. */
    private void clipDialog(final int idx) {
        if (busy || idx < 0 || idx >= pieces.size()) {
            return;
        }
        final VideoComposer.Seg sg = pieces.get(idx).s;
        final float[] speed = {sg.speed};
        final boolean[] rev = {sg.reverse}, mh = {sg.mirH}, mv = {sg.mirV};
        final int[] look = {sg.look}, rot = {sg.rot};
        final float[] vol = {sg.vol};
        final float[] expo = {sg.exposure};
        final float[] zm = sg.zoom.clone();
        final Uri[] snd = {sg.snd};
        final long[] sndDur = {sg.sndDurUs}, sndStart = {sg.sndStartUs}, sFin = {sg.sndFadeInUs},
                sFout = {sg.sndFadeOutUs};
        final int[] sCurve = {sg.sndCurve}, sMode = {sg.sndMode};
        final MediaPlayer[] sTest = new MediaPlayer[1];
        final Runnable[] upd = new Runnable[1];
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(C_CARD, 20));
        box.setPadding(dp(20), dp(20), dp(20), dp(16));
        TextView ttl = text("Modifica clip", 18, R.color.text, true);
        box.addView(ttl);
        TextView sub = text(pieces.get(idx).name, 12, R.color.text_dim, false);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        box.addView(sub);
        ScrollView sv = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        sv.addView(body, new ViewGroup.LayoutParams(MATCH, WRAP));
        box.addView(sv, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        final boolean isImg = pieces.get(idx).isImage();
        final long[] durUs = {sg.endUs - sg.startUs};
        final TextView[] durT = new TextView[1];

        // ---- etichetta: sostituisce il nome nell'elenco delle clip
        LinearLayout secT = section(body, "Tag Clip");
        final EditText tagEt = new EditText(this);
        tagEt.setSingleLine(true);
        tagEt.setTextColor(C_TEXT);
        tagEt.setHintTextColor(C_DIM);
        tagEt.setTextSize(15);
        tagEt.setHint("es. Intro, Interviste, Finale");
        tagEt.setText(pieces.get(idx).tag);
        tagEt.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
        tagEt.setBackground(round(C_BG, 12));
        tagEt.setPadding(dp(12), dp(10), dp(12), dp(10));
        secT.addView(tagEt, new LinearLayout.LayoutParams(MATCH, WRAP));

        // ---- durata (solo immagini)
        if (isImg) {
            LinearLayout secD = section(body, "Durata dell'immagine");
            durT[0] = text("", 22, R.color.accent, true);
            durT[0].setGravity(Gravity.CENTER);
            secD.addView(durT[0], new LinearLayout.LayoutParams(MATCH, WRAP));
            long fileUs = durationOf(sg.uri) * 1000;
            final long maxUs = Math.max(100000L, Math.min(ImageVideo.MAX_SEC * 1000000L, fileUs - sg.startUs));
            final int dSteps = Math.max(1, imgDurIdx(maxUs / 1000));
            SeekBar durB = seek(new SimpleSeek() {
                @Override
                public void onProgressChanged(SeekBar sb, int p, boolean user) {
                    if (!user) {
                        return;
                    }
                    durUs[0] = Math.min(maxUs, imgDurMs(p) * 1000L);
                    if (upd[0] != null) {
                        upd[0].run();
                    }
                }
            });
            durB.setMax(dSteps);
            durB.setProgress(Math.max(0, Math.min(dSteps, imgDurIdx(durUs[0] / 1000))));
            secD.addView(durB, new LinearLayout.LayoutParams(MATCH, WRAP));
            secD.addView(text("Da 0.1 a " + String.format(Locale.US, "%.0f", maxUs / 1e6)
                    + " secondi. Le clip dopo questa si spostano di conseguenza.", 11, R.color.text_dim, false));
        }

        final TextView sumText = text("", 13, R.color.accent, true);

        // ---- velocita': slider a scatti
        LinearLayout secV = section(body, "Velocita'");
        if (isImg) {
            secV.setVisibility(View.GONE);
        }
        final TextView speedText = text("", 22, R.color.accent, true);
        speedText.setGravity(Gravity.CENTER);
        secV.addView(speedText, new LinearLayout.LayoutParams(MATCH, WRAP));
        final SeekBar speedBar = seek(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                speed[0] = SPEEDS[Math.max(0, Math.min(SPEEDS.length - 1, p))];
                if (upd[0] != null) {
                    upd[0].run();
                }
            }
        });
        speedBar.setMax(SPEEDS.length - 1);
        int sIdx = 0;
        for (int i = 0; i < SPEEDS.length; i++) {
            if (Math.abs(SPEEDS[i] - sg.speed) < Math.abs(SPEEDS[sIdx] - sg.speed)) {
                sIdx = i;
            }
        }
        speedBar.setProgress(sIdx);
        secV.addView(speedBar, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout ends = new LinearLayout(this);
        TextView e1 = text("×0.1 lento", 11, R.color.text_dim, false);
        TextView e2 = text("↺ ×1", 12, R.color.accent, true);
        e2.setOnClickListener(v -> {
            for (int i = 0; i < SPEEDS.length; i++) {
                if (SPEEDS[i] == 1f) {
                    speedBar.setProgress(i);
                }
            }
        });
        TextView e3 = text("veloce ×10", 11, R.color.text_dim, false);
        e2.setGravity(Gravity.CENTER);
        e3.setGravity(Gravity.END);
        ends.addView(e1, new LinearLayout.LayoutParams(0, WRAP, 1f));
        ends.addView(e2, new LinearLayout.LayoutParams(0, WRAP, 1f));
        ends.addView(e3, new LinearLayout.LayoutParams(0, WRAP, 1f));
        secV.addView(ends, new LinearLayout.LayoutParams(MATCH, WRAP));

        // ---- da che istante a che istante della clip
        final long srcLen = sg.endUs - sg.startUs;
        final long[] rng = {0, srcLen};
        final int steps = (int) (srcLen / 100000);
        final TextView rangeClip = text("", 13, R.color.text, true);
        final TextView rangeVid = text("", 12, R.color.text_dim, false);
        final SeekBar[] rBar = new SeekBar[2];
        if (steps >= 3) {
            TextView rl = text("Parte della clip a cui applicare la velocità", 12, R.color.text_dim, false);
            secV.addView(rl, lp(MATCH, WRAP, 0, 14));
            secV.addView(rangeClip, lp(MATCH, WRAP, 0, 4));
            secV.addView(rangeVid, new LinearLayout.LayoutParams(MATCH, WRAP));
            secV.addView(text("Da", 11, R.color.text_dim, false), lp(MATCH, WRAP, 0, 6));
            rBar[0] = seek(new SimpleSeek() {
                @Override
                public void onProgressChanged(SeekBar sb, int p, boolean user) {
                    if (!user) {
                        return;
                    }
                    long v = Math.min(p * 100000L, rng[1] - 100000L);
                    rng[0] = Math.max(0, v);
                    if (rng[0] != p * 100000L) {
                        sb.setProgress((int) (rng[0] / 100000));
                    }
                    if (upd[0] != null) {
                        upd[0].run();
                    }
                }
            });
            rBar[0].setMax(steps);
            secV.addView(rBar[0], new LinearLayout.LayoutParams(MATCH, WRAP));
            secV.addView(text("A", 11, R.color.text_dim, false));
            rBar[1] = seek(new SimpleSeek() {
                @Override
                public void onProgressChanged(SeekBar sb, int p, boolean user) {
                    if (!user) {
                        return;
                    }
                    long v = p >= steps ? srcLen : p * 100000L;
                    rng[1] = Math.min(srcLen, Math.max(v, rng[0] + 100000L));
                    if (rng[1] != v) {
                        sb.setProgress((int) Math.min(steps, rng[1] / 100000));
                    }
                    if (upd[0] != null) {
                        upd[0].run();
                    }
                }
            });
            rBar[1].setMax(steps);
            rBar[1].setProgress(steps);
            secV.addView(rBar[1], new LinearLayout.LayoutParams(MATCH, WRAP));
        }

        // ---- orientamento e direzione
        LinearLayout secO = section(body, isImg ? "Orientamento" : "Orientamento e direzione");
        final TextView rotL = optChip( "↶  90° sinistra"), rotR = optChip( "90° destra  ↷");
        rotL.setTextSize(13);
        rotR.setTextSize(13);
        rotL.setOnClickListener(v -> {
            rot[0] = (rot[0] + 3) % 4;
            upd[0].run();
        });
        rotR.setOnClickListener(v -> {
            rot[0] = (rot[0] + 1) % 4;
            upd[0].run();
        });
        LinearLayout rr = new LinearLayout(this);
        rr.addView(rotL, lp(0, dp(Ui.H_CHIP), 0, 0, 1f));
        rr.addView(rotR, lp(0, dp(Ui.H_CHIP), 6, 0, 1f));
        secO.addView(rr, lp(MATCH, WRAP, 0, 6));
        final boolean[] syncSw = {false};
        final Switch swH = switchRow(secO, "Specchio orizzontale", on -> {
            mh[0] = on;
            upd[0].run();
        }, syncSw);
        final Switch swV = switchRow(secO, "Specchio verticale", on -> {
            mv[0] = on;
            upd[0].run();
        }, syncSw);
        final Switch swR = switchRow(secO, "Reverse (riproduzione al contrario)", on -> {
            rev[0] = on;
            upd[0].run();
        }, syncSw);
        if (isImg) {
            ((View) swR.getParent()).setVisibility(View.GONE);    // reverse non ha senso su un'immagine ferma
        }

        // ---- aspetto: anteprima, esposizione ed effetti
        LinearLayout secA = section(body, "Aspetto");
        final ImageView expPrev = new ImageView(this);
        expPrev.setScaleType(ImageView.ScaleType.FIT_CENTER);
        expPrev.setBackground(round(0xFF000000, 12));
        secA.addView(expPrev, new LinearLayout.LayoutParams(MATCH, dp(170)));
        secA.addView(text("Esposizione", 13, R.color.text_dim, false), lp(MATCH, WRAP, 0, 12));
        final TextView expText = text("", 14, R.color.accent, true);
        expText.setGravity(Gravity.CENTER);
        secA.addView(expText, lp(MATCH, WRAP, 0, 6));
        final SeekBar expBar = seek(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                if (!user) {
                    return;
                }
                expo[0] = (p - 20) / 10f;       // -2.0 .. +2.0 EV a passi di 0.1
                if (Math.abs(expo[0]) < 0.05f) {
                    expo[0] = 0f;
                }
                expText.setText(expLabel(expo[0]));
                applyExpPreview(expPrev, expo[0], look[0]);
            }
        });
        expBar.setMax(40);
        expBar.setProgress(Math.round(expo[0] * 10) + 20);
        expText.setText(expLabel(expo[0]));
        secA.addView(expBar, new LinearLayout.LayoutParams(MATCH, WRAP));
        secA.addView(text("Effetti", 13, R.color.text_dim, false), lp(MATCH, WRAP, 0, 12));
        final TextView[] lc = new TextView[VideoComposer.LOOK_NAMES.length];
        final int[] dots = {0xFFFFFFFF, 0xFF9E9E9E, 0xFFB08455, 0xFF3F51B5, 0xFFFF4081, 0xFF42A5F5, 0xFFFFA726};
        final HorizontalScrollView lookScroll = new HorizontalScrollView(this);
        lookScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout lrow = new LinearLayout(this);
        lookScroll.addView(lrow, new ViewGroup.LayoutParams(WRAP, WRAP));
        for (int i = 0; i < lc.length; i++) {
            final int li = i;
            android.text.SpannableString ss = new android.text.SpannableString("●  " + VideoComposer.LOOK_NAMES[i]);
            ss.setSpan(new android.text.style.ForegroundColorSpan(dots[i % dots.length]), 0, 1,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            lc[i] = optChip("");
            lc[i].setText(ss);
            lc[i].setTextSize(13);
            lc[i].setPadding(dp(14), 0, dp(14), 0);
            lc[i].setOnClickListener(v -> {
                look[0] = li;
                upd[0].run();
            });
            lrow.addView(lc[i], lp(WRAP, dp(Ui.H_CHIP), i == 0 ? 0 : 6, 0));
        }
        secA.addView(lookScroll, lp(MATCH, WRAP, 0, 6));
        lookScroll.post(() -> lookScroll.scrollTo(Math.max(0, lc[look[0]].getLeft() - dp(40)), 0));

        // anteprima: fotogramma sotto il cursore se appartiene alla clip, altrimenti il primo della clip
        {
            long cumUs = 0;
            for (int i = 0; i < idx; i++) {
                cumUs += VideoComposer.lengthUs(pieces.get(i).s, i == 0);
            }
            long local = timeline.pos * 1000 - cumUs;
            long bodyLen = sg.bodyUs();
            final boolean onClip = local >= 0 && local < bodyLen;
            long at;
            if (onClip) {
                at = sg.reverse ? sg.endUs - Math.round(local * (double) sg.speed)
                        : sg.startUs + Math.round(local * (double) sg.speed);
            } else {
                at = sg.reverse ? sg.endUs - 1000 : sg.startUs;
            }
            final long eAt = Math.max(sg.startUs, Math.min(sg.endUs - 1000, at));
            final Uri eUri = sg.uri;
            new Thread(() -> {
                android.graphics.Bitmap eb = null;
                MediaMetadataRetriever er = new MediaMetadataRetriever();
                try {
                    er.setDataSource(this, eUri);
                    eb = er.getScaledFrameAtTime(Math.max(0, eAt), MediaMetadataRetriever.OPTION_CLOSEST, 640, 640);
                } catch (Exception ignored) {
                } finally {
                    try {
                        er.release();
                    } catch (Exception ignored) {
                    }
                }
                final android.graphics.Bitmap ef = eb;
                runOnUiThread(() -> {
                    if (!d.isShowing()) {
                        return;
                    }
                    if (ef != null) {
                        expPrev.setImageBitmap(ef);
                        applyExpPreview(expPrev, expo[0], look[0]);
                    }
                });
            }).start();
        }

        // ---- zoom dinamico
        LinearLayout secZ = section(body, "Zoom dinamico");
        final ZoomBox zoomBox = new ZoomBox(this, zm, C_BTN_ON_CARD, () -> upd[0].run());
        secZ.addView(zoomBox, new LinearLayout.LayoutParams(MATCH, WRAP));
        zoomBox.setFrameOrient(rot[0], mh[0], mv[0]);
        final Uri zUri = sg.uri;
        final long zAt = sg.startUs;
        new Thread(() -> {
            android.graphics.Bitmap zb = null;
            MediaMetadataRetriever zr = new MediaMetadataRetriever();
            try {
                zr.setDataSource(this, zUri);
                zb = zr.getScaledFrameAtTime(Math.max(0, zAt), MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 640, 640);
            } catch (Exception ignored) {
            } finally {
                try {
                    zr.release();
                } catch (Exception ignored) {
                }
            }
            final android.graphics.Bitmap zf = zb;
            runOnUiThread(() -> {
                if (zf != null && d.isShowing()) {
                    zoomBox.setFrame(zf);
                }
            });
        }).start();

        // ---- audio
        LinearLayout secS = section(body, "Audio");
        final TextView volText = text("", 14, R.color.text, false);
        secS.addView(volText);
        if (isImg) {
            volText.setVisibility(View.GONE);   // l'immagine non ha audio proprio
        }
        final SeekBar volBar = seek(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                vol[0] = p / 10f;
                if (upd[0] != null) {
                    upd[0].run();
                }
            }
        });
        volBar.setMax(20);
        volBar.setProgress(Math.round(sg.vol * 10));
        secS.addView(volBar, new LinearLayout.LayoutParams(MATCH, WRAP));
        if (isImg) {
            volBar.setVisibility(View.GONE);
        }

        // colonna sonora della sola clip
        TextView sTitle = text("Colonna sonora della clip", 13, R.color.text_dim, true);
        sTitle.setPadding(0, dp(16), 0, dp(8));
        secS.addView(sTitle);
        LinearLayout sRow = new LinearLayout(this);
        sRow.setGravity(Gravity.CENTER_VERTICAL);
        final TextView sName = text("Nessuna", 13, R.color.text_dim, false);
        final LinearLayout sBox = new LinearLayout(this);
        sBox.setOrientation(LinearLayout.VERTICAL);
        sBox.setVisibility(snd[0] != null ? View.VISIBLE : View.GONE);
        final TextView sStartText = text("", 14, R.color.text, false);
        final TextView sFinText = text("", 14, R.color.text, false);
        final TextView sFoutText = text("", 14, R.color.text, false);
        final SeekBar sStartBar = new SeekBar(this);
        final SeekBar sFinBar = new SeekBar(this);
        final SeekBar sFoutBar = new SeekBar(this);
        final TextView[] sCurveChips = new TextView[2];
        final RadioGroup sModeGroup = new RadioGroup(this);
        final Button sTestBtn = btn("▶  Ascolta", C_BTN_ON_CARD, C_ACCENT, null);
        final Runnable[] sUpd = new Runnable[1];
        final Runnable stopTest = () -> {
            if (sTest[0] != null) {
                try {
                    sTest[0].release();
                } catch (Exception ignored) {
                }
                sTest[0] = null;
            }
            sTestBtn.setText("▶  Ascolta");
        };
        sUpd[0] = () -> {
            sName.setText(snd[0] == null ? "Nessuna" : queryName(snd[0]) + " (" + fmt(sndDur[0] / 1000) + ")");
            sStartText.setText("La colonna sonora parte da: " + fmt(sndStart[0] / 1000) + " (su " + fmt(sndDur[0] / 1000) + ")");
            sFinText.setText(sFin[0] <= 0 ? "Dissolvenza in entrata: nessuna"
                    : "Dissolvenza in entrata: " + String.format(Locale.US, "%.1f", sFin[0] / 1e6) + " s");
            sFoutText.setText(sFout[0] <= 0 ? "Dissolvenza in uscita: nessuna"
                    : "Dissolvenza in uscita: " + String.format(Locale.US, "%.1f", sFout[0] / 1e6) + " s");
            for (int i = 0; i < 2; i++) {
                styleOpt(sCurveChips[i], sCurve[0] == i);
            }
        };
        sRow.addView(btn("♪  Scegli audio", C_BTN_ON_CARD, C_TEXT, v -> {
            clipSndCb = u -> {
                long dd = durationOf(u);
                if (dd <= 0) {
                    Toast.makeText(this, "File audio non leggibile.", Toast.LENGTH_LONG).show();
                    return;
                }
                stopTest.run();
                snd[0] = u;
                sndDur[0] = dd * 1000;
                sndStart[0] = 0;
                sStartBar.setMax((int) Math.max(1, (dd - 1000) / 100));
                sStartBar.setProgress(0);
                sBox.setVisibility(View.VISIBLE);
                sUpd[0].run();
            };
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("audio/*");
            try {
                startActivityForResult(it, REQ_CLIP_SND);
            } catch (Exception e) {
                Toast.makeText(this, "Impossibile aprire il selettore di file.", Toast.LENGTH_LONG).show();
            }
        }), new LinearLayout.LayoutParams(WRAP, dp(Ui.H_BTN)));
        sName.setPadding(dp(12), 0, dp(8), 0);
        sName.setSingleLine(true);
        sName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        sRow.addView(sName, new LinearLayout.LayoutParams(0, WRAP, 1f));
        sRow.addView(btn("✕", C_BTN_ON_CARD, C_DANGER, v -> {
            stopTest.run();
            snd[0] = null;
            sndDur[0] = 0;
            sndStart[0] = 0;
            sBox.setVisibility(View.GONE);
            sUpd[0].run();
        }), new LinearLayout.LayoutParams(dp(Ui.H_BTN), dp(Ui.H_BTN)));
        secS.addView(sRow, new LinearLayout.LayoutParams(MATCH, WRAP));
        secS.addView(sBox, new LinearLayout.LayoutParams(MATCH, WRAP));

        sStartText.setPadding(0, dp(14), 0, 0);
        sBox.addView(sStartText);
        sStartBar.setProgressTintList(ColorStateList.valueOf(C_ACCENT));
        sStartBar.setThumbTintList(ColorStateList.valueOf(C_ACCENT));
        sStartBar.setMax((int) Math.max(1, (sndDur[0] / 1000 - 1000) / 100));
        sStartBar.setProgress((int) (sndStart[0] / 100000));
        sStartBar.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                if (!user) {
                    return;
                }
                sndStart[0] = p * 100000L;
                sUpd[0].run();
            }
        });
        sBox.addView(sStartBar, new LinearLayout.LayoutParams(MATCH, WRAP));
        sTestBtn.setOnClickListener(v -> {
            if (sTest[0] != null) {
                stopTest.run();
                return;
            }
            if (snd[0] == null) {
                return;
            }
            stopSoundTest();
            videoView.pause();
            playBtn.setText("▶");
            soundPause();
            try {
                final MediaPlayer m = new MediaPlayer();
                sTest[0] = m;
                m.setDataSource(this, snd[0]);
                m.setOnPreparedListener(mp -> {
                    try {
                        mp.seekTo((int) (sndStart[0] / 1000));
                        mp.start();
                    } catch (Exception ignored) {
                    }
                });
                m.setOnCompletionListener(mp -> stopTest.run());
                m.setOnErrorListener((mp, w1, w2) -> {
                    stopTest.run();
                    return true;
                });
                m.prepareAsync();
                sTestBtn.setText("■  Ferma");
            } catch (Exception e) {
                stopTest.run();
            }
        });
        sBox.addView(sTestBtn, lp(MATCH, dp(Ui.H_BTN), 0, 8));

        TextView sMl = text("Come usarla", 13, R.color.text_dim, false);
        sMl.setPadding(0, dp(14), 0, dp(2));
        sBox.addView(sMl);
        sModeGroup.addView(radio("Sovrapposta: si sente insieme a tutto il resto", 2101));
        sModeGroup.addView(radio("Sostituisce la colonna sonora generale in questa clip (l'audio della clip resta)", 2102));
        sModeGroup.addView(radio("Sostituisce tutto l'audio in questa clip (anche quello originale)", 2103));
        sModeGroup.check(2101 + sMode[0]);
        sModeGroup.setOnCheckedChangeListener((g2, id) -> sMode[0] = id - 2101);
        sBox.addView(sModeGroup, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView sFl = text("Dissolvenze della colonna sonora della clip", 13, R.color.text_dim, false);
        sFl.setPadding(0, dp(14), 0, dp(2));
        sBox.addView(sFl);
        sFinText.setPadding(0, dp(6), 0, 0);
        sBox.addView(sFinText);
        sFinBar.setProgressTintList(ColorStateList.valueOf(C_ACCENT));
        sFinBar.setThumbTintList(ColorStateList.valueOf(C_ACCENT));
        sFinBar.setMax(150);
        sFinBar.setProgress((int) (sFin[0] / 100000));
        sFinBar.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                if (!user) {
                    return;
                }
                sFin[0] = p * 100000L;
                sUpd[0].run();
            }
        });
        sBox.addView(sFinBar, new LinearLayout.LayoutParams(MATCH, WRAP));
        sFoutText.setPadding(0, dp(6), 0, 0);
        sBox.addView(sFoutText);
        sFoutBar.setProgressTintList(ColorStateList.valueOf(C_ACCENT));
        sFoutBar.setThumbTintList(ColorStateList.valueOf(C_ACCENT));
        sFoutBar.setMax(150);
        sFoutBar.setProgress((int) (sFout[0] / 100000));
        sFoutBar.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                if (!user) {
                    return;
                }
                sFout[0] = p * 100000L;
                sUpd[0].run();
            }
        });
        sBox.addView(sFoutBar, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout sCurveRow = new LinearLayout(this);
        String[] scn = {"Lineare", "Morbida"};
        for (int i = 0; i < 2; i++) {
            final int ci = i;
            sCurveChips[i] = optChip(scn[i]);
            sCurveChips[i].setOnClickListener(v -> {
                sCurve[0] = ci;
                sUpd[0].run();
            });
            sCurveRow.addView(sCurveChips[i], lp(0, dp(Ui.H_CHIP), i == 0 ? 0 : 6, 0, 1f));
        }
        sBox.addView(sCurveRow, lp(MATCH, WRAP, 0, 10));
        TextView sNote = text("Parte dall'inizio della clip e si ferma alla sua fine. Le dissolvenze sono "
                + "dentro la clip.", 12, R.color.text_dim, false);
        sNote.setPadding(0, dp(6), 0, 0);
        sBox.addView(sNote);
        sUpd[0].run();

        body.addView(sumText, lp(MATCH, WRAP, 0, 14));
        TextView hint = text("Con velocita' diversa da ×1 anche il tono dell'audio cambia. Il reverse e' piu' lento "
                + "da elaborare perche' legge un fotogramma alla volta. Gli effetti e i testi che hai gia' messo "
                + "restano agli stessi istanti del video.", 11, R.color.text_dim, false);
        body.addView(hint, lp(MATCH, WRAP, 0, 8));
        if (isImg) {
            hint.setText("Un'immagine non ha audio proprio: puoi pero' darle una colonna sonora. Gli effetti e i "
                    + "testi che hai gia' messo restano agli stessi istanti del video.");
        }

        upd[0] = () -> {
            speedText.setText(speedLabel(speed[0]) + (speed[0] < 1f ? "  rallentatore" : speed[0] > 1f ? "  accelerato" : "  normale"));
            styleOpt(rotL, false);
            styleOpt(rotR, false);
            zoomBox.setFrameOrient(rot[0], mh[0], mv[0]);
            syncSw[0] = true;
            swH.setChecked(mh[0]);
            swV.setChecked(mv[0]);
            swR.setChecked(rev[0]);
            syncSw[0] = false;
            for (int i = 0; i < lc.length; i++) {
                styleOpt(lc[i], look[0] == i);
            }
            applyExpPreview(expPrev, expo[0], look[0]);
            volText.setText(vol[0] == 0f ? "Audio della clip: muto"
                    : "Volume dell'audio della clip: " + Math.round(vol[0] * 100) + "%");
            long oldB = sg.bodyUs();
            boolean partial = rng[0] > 0 || rng[1] < srcLen;
            boolean split = partial && speed[0] != sg.speed;
            long newB = split ? Math.round(rng[0] / (double) sg.speed + (rng[1] - rng[0]) / (double) speed[0]
                    + (srcLen - rng[1]) / (double) sg.speed)
                    : Math.round(srcLen / (double) speed[0]);
            newB = Math.max(1, newB);
            if (isImg) {
                newB = durUs[0];
                durT[0].setText(String.format(Locale.US, "%.1f s", durUs[0] / 1e6));
            }
            sumText.setText("Durata della clip: " + fmt(oldB / 1000) + " → " + fmt(newB / 1000));
            if (rBar[0] != null) {
                long cumB = 0;
                for (int i = 0; i < idx; i++) {
                    cumB += VideoComposer.lengthUs(pieces.get(i).s, i == 0);
                }
                long bodyStart = cumB + (idx > 0 && sg.trans > 0 ? sg.transUs : 0);
                long offOut = Math.round((rev[0] ? srcLen - rng[1] : rng[0]) / (double) sg.speed);
                long vs = bodyStart + offOut;
                long ve = vs + Math.round((rng[1] - rng[0]) / (double) speed[0]);
                if (!partial) {
                    rangeClip.setText("Tutta la clip  (" + fmt(srcLen / 1000) + ")");
                    rangeVid.setText("Nel video: " + fmt(bodyStart / 1000) + " → "
                            + fmt((bodyStart + newB) / 1000));
                } else {
                    rangeClip.setText("Nella clip: " + fmt(rng[0] / 1000) + " → " + fmt(rng[1] / 1000));
                    rangeVid.setText("Nel video: " + fmt(vs / 1000) + " → " + fmt(ve / 1000)
                            + (split ? "" : "   (cambia la velocità per applicarla a questa parte)"));
                }
            }
        };
        upd[0].run();

        LinearLayout br = new LinearLayout(this);
        br.addView(btn("Ripristina", C_CARD2, C_DANGER, v -> {
            speed[0] = 1f;
            rev[0] = false;
            mh[0] = false;
            mv[0] = false;
            look[0] = 0;
            expo[0] = 0f;
            expBar.setProgress(20);
            expText.setText(expLabel(0f));
            applyExpPreview(expPrev, 0f, 0);
            rot[0] = 0;
            vol[0] = 1f;
            rng[0] = 0;
            rng[1] = srcLen;
            if (rBar[0] != null) {
                rBar[0].setProgress(0);
                rBar[1].setProgress(steps);
            }
            zm[0] = 1f;
            zm[1] = 1f;
            zm[2] = 0.5f;
            zm[3] = 0.5f;
            zm[4] = 1f;
            zoomBox.refresh();
            stopTest.run();
            snd[0] = null;
            sndDur[0] = 0;
            sndStart[0] = 0;
            sFin[0] = 0;
            sFout[0] = 0;
            sCurve[0] = 1;
            sMode[0] = 0;
            sModeGroup.check(2101);
            sFinBar.setProgress(0);
            sFoutBar.setProgress(0);
            sBox.setVisibility(View.GONE);
            volBar.setProgress(10);
            for (int i = 0; i < SPEEDS.length; i++) {
                if (SPEEDS[i] == 1f) {
                    speedBar.setProgress(i);
                }
            }
            upd[0].run();
        }), lp(0, dp(46), 0, 0, 1f));
        br.addView(btn("Annulla", C_CARD2, C_TEXT, v -> d.dismiss()), lp(0, dp(46), 6, 0, 1f));
        br.addView(btn("Applica", C_ACCENT, Color.BLACK, v -> {
            d.dismiss();
            pieces.get(idx).tag = tagEt.getText().toString().trim();
            pendingDurUs = isImg ? durUs[0] : -1;
            pendingExp = expo[0];
            sg.snd = snd[0];
            sg.sndDurUs = sndDur[0];
            sg.sndStartUs = sndStart[0];
            sg.sndFadeInUs = sFin[0];
            sg.sndFadeOutUs = sFout[0];
            sg.sndCurve = sCurve[0];
            sg.sndMode = sMode[0];
            if ((rng[0] > 0 || rng[1] < srcLen) && speed[0] != sg.speed) {
                splitSpeed(idx, rng[0], rng[1], speed[0], rev[0], vol[0], mh[0], mv[0], look[0], rot[0], zm);
            } else {
                setClipMods(idx, speed[0], rev[0], vol[0], mh[0], mv[0], look[0], rot[0], zm);
            }
            refreshClips();
        }), lp(0, dp(46), 6, 0, 1f));
        box.addView(br, lp(MATCH, WRAP, 0, 14));
        d.setContentView(box);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            w.setDimAmount(0.6f);
            int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.9f);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.94f), maxH);
        }
        d.setOnDismissListener(dl -> {
            stopTest.run();
            clipSndCb = null;
        });
        d.show();
    }

    /**
     * Cambia la velocita' solo da 'a' a 'b' (us dall'inizio della parte usata della clip): la clip viene
     * divisa in due o tre tratti, gli altri mantengono la velocita' di prima.
     */
    private void splitSpeed(int idx, long a, long b, float speed, boolean reverse, float vol, boolean mh,
                            boolean mv, int look, int rot, float[] zoom) {
        if (busy || idx < 0 || idx >= pieces.size()) {
            return;
        }
        final VideoComposer.Seg sg = pieces.get(idx).s;
        if (!Float.isNaN(pendingExp)) {
            sg.exposure = pendingExp;
            pendingExp = Float.NaN;
        }
        final String name = pieces.get(idx).name;
        final Piece origPc = pieces.get(idx);
        Snap sn = snap();
        long cum = 0;
        for (int i = 0; i < idx; i++) {
            cum += VideoComposer.lengthUs(pieces.get(i).s, i == 0);
        }
        final long oldLen = VideoComposer.lengthUs(sg, idx == 0);
        final long srcLen = sg.endUs - sg.startUs;
        final float oldSp = sg.speed;
        final long oldTr = idx > 0 && sg.trans > 0 ? sg.transUs : 0;
        // sotto-intervalli della sorgente (offset dall'inizio) e relative velocita'
        List<long[]> rg = new ArrayList<>();
        List<Float> sp = new ArrayList<>();
        if (a > 0) {
            rg.add(new long[]{0, a});
            sp.add(oldSp);
        }
        rg.add(new long[]{a, b});
        sp.add(speed);
        if (b < srcLen) {
            rg.add(new long[]{b, srcLen});
            sp.add(oldSp);
        }
        final boolean rv = reverse;
        if (rv) {
            java.util.Collections.reverse(rg);
            java.util.Collections.reverse(sp);
        }
        // durata di ogni tratto nel video e frazione di clip percorsa (per lo zoom)
        double tot = 0;
        double[] ln = new double[rg.size()];
        for (int i = 0; i < ln.length; i++) {
            ln[i] = (rg.get(i)[1] - rg.get(i)[0]) / (double) sp.get(i);
            tot += ln[i];
        }
        List<Piece> parts = new ArrayList<>();
        double acc = 0;
        for (int i = 0; i < ln.length; i++) {
            VideoComposer.Seg p = sg.copy();
            p.startUs = sg.startUs + rg.get(i)[0];
            p.endUs = sg.startUs + rg.get(i)[1];
            p.speed = sp.get(i);
            p.reverse = reverse;
            p.vol = vol;
            p.mirH = mh;
            p.mirV = mv;
            p.look = look;
            p.rot = rot;
            p.zoom = zoom.clone();
            if (i > 0) {
                p.trans = 0;
                p.transUs = 0;
            }
            if (zoom[0] != 1f || zoom[1] != 1f) {
                // lo zoom prosegue da un tratto al successivo (nei tratti intermedi la curva e' lineare)
                boolean soft = zoom[4] >= 0.5f;
                p.zoom[0] = VideoFx.zoomAt(zoom[0], zoom[1], soft, acc / tot);
                p.zoom[1] = VideoFx.zoomAt(zoom[0], zoom[1], soft, (acc + ln[i]) / tot);
                if (ln.length > 1) {
                    p.zoom[4] = 0f;
                }
            }
            if (sg.snd != null) {
                p.sndStartUs = sg.sndStartUs + Math.round(acc);
                p.sndFadeInUs = i == 0 ? sg.sndFadeInUs : 0;
                p.sndFadeOutUs = i == ln.length - 1 ? sg.sndFadeOutUs : 0;
            }
            acc += ln[i];
            parts.add(new Piece(p, name).meta(origPc));
        }
        long newLen = 0;
        for (int i = 0; i < parts.size(); i++) {
            newLen += VideoComposer.lengthUs(parts.get(i).s, idx == 0 && i == 0);
        }
        pieces.remove(idx);
        pieces.addAll(idx, parts);
        final long fcum = cum;
        final long newTr = idx > 0 && sg.trans > 0 ? sg.transUs : 0;
        final List<long[]> frg = rg;
        final List<Float> fsp = sp;
        final long fNewLen = newLen;
        remapMapped(x -> {
            if (x <= fcum) {
                return x;
            }
            if (x >= fcum + oldLen) {
                return x + (fNewLen - oldLen);
            }
            long inner = x - fcum;
            if (inner <= oldTr) {
                return x;
            }
            long o = Math.round((inner - oldTr) * (double) oldSp);
            o = Math.max(0, Math.min(srcLen, o));
            if (rv) {
                o = srcLen - o;
            }
            double t = 0;
            for (int i = 0; i < frg.size(); i++) {
                long ps = frg.get(i)[0], pe = frg.get(i)[1];
                if (o >= ps && o <= pe) {
                    t += (rv ? (pe - o) : (o - ps)) / (double) fsp.get(i);
                    break;
                }
                t += (pe - ps) / (double) fsp.get(i);
            }
            return fcum + newTr + Math.round(t);
        });
        rebuild(cum / 1000, sn);
    }

    /** Anteprima di esposizione ed effetto: stesse formule dello shader (look applicato dopo 2^EV). */
    private static void applyExpPreview(ImageView iv, float ev, int look) {
        float g = (float) Math.pow(2.0, ev);
        android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
        cm.setScale(g, g, g, 1f);
        final float lr = 0.299f, lg = 0.587f, lb = 0.114f;
        float[] m = null;
        switch (look) {
            case 1:
                m = new float[]{lr, lg, lb, 0, 0, lr, lg, lb, 0, 0, lr, lg, lb, 0, 0, 0, 0, 0, 1, 0};
                break;
            case 2:
                m = new float[]{lr * 1.07f, lg * 1.07f, lb * 1.07f, 0, 0, lr * .74f, lg * .74f, lb * .74f, 0, 0,
                        lr * .43f, lg * .43f, lb * .43f, 0, 0, 0, 0, 0, 1, 0};
                break;
            case 3:
                m = new float[]{-1, 0, 0, 0, 255, 0, -1, 0, 0, 255, 0, 0, -1, 0, 255, 0, 0, 0, 1, 0};
                break;
            case 4: {
                float s = 1.7f, c = 1.1f, o = -0.05f * 255f;
                float a0 = (s + (1 - s) * lr) * c, a1 = (1 - s) * lg * c, a2 = (1 - s) * lb * c;
                float b0 = (1 - s) * lr * c, b1 = (s + (1 - s) * lg) * c, b2 = (1 - s) * lb * c;
                float c0 = (1 - s) * lr * c, c1 = (1 - s) * lg * c, c2 = (s + (1 - s) * lb) * c;
                m = new float[]{a0, a1, a2, 0, o, b0, b1, b2, 0, o, c0, c1, c2, 0, o, 0, 0, 0, 1, 0};
                break;
            }
            case 5:
                m = new float[]{.9f, 0, 0, 0, -5, 0, .97f, 0, 0, 0, 0, 0, 1.12f, 0, 10, 0, 0, 0, 1, 0};
                break;
            case 6:
                m = new float[]{1.12f, 0, 0, 0, 8, 0, 1f, 0, 0, 3, 0, 0, .88f, 0, -8, 0, 0, 0, 1, 0};
                break;
            default:
                break;
        }
        if (m != null) {
            cm.postConcat(new android.graphics.ColorMatrix(m));
        }
        iv.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));
    }

    private float pendingExp = Float.NaN;   // nuova esposizione (applicata da setClipMods / splitSpeed)

    private static String expLabel(float e) {
        return e == 0f ? "Esposizione originale" : String.format(Locale.US, "%+.1f EV", e);
    }

    private long pendingDurUs = -1;   // nuova durata di una clip immagine (applicata da setClipMods)

    private void setClipMods(int idx, float speed, boolean reverse, float vol, boolean mh, boolean mv, int look,
                             int rot, float[] zoom) {
        if (busy || idx < 0 || idx >= pieces.size()) {
            return;
        }
        VideoComposer.Seg sg = pieces.get(idx).s;
        final long newDur = pendingDurUs;
        pendingDurUs = -1;
        final boolean durCh = newDur > 0 && newDur != sg.endUs - sg.startUs;
        final boolean expCh = !Float.isNaN(pendingExp) && pendingExp != sg.exposure;
        final float newExp = pendingExp;
        pendingExp = Float.NaN;
        if (!durCh && !expCh && sg.speed == speed && sg.reverse == reverse && sg.vol == vol && sg.mirH == mh && sg.mirV == mv
                && sg.look == look && sg.rot == rot && java.util.Arrays.equals(sg.zoom, zoom)) {
            return;
        }
        Snap sn = snap();
        long cum = 0;
        for (int i = 0; i < idx; i++) {
            cum += VideoComposer.lengthUs(pieces.get(i).s, i == 0);
        }
        long oldLen = VideoComposer.lengthUs(sg, idx == 0);
        sg.speed = speed;
        sg.reverse = reverse;
        sg.vol = vol;
        sg.mirH = mh;
        sg.mirV = mv;
        sg.look = look;
        sg.rot = rot;
        sg.zoom = zoom.clone();
        if (expCh) {
            sg.exposure = newExp;
        }
        if (durCh) {
            sg.endUs = sg.startUs + newDur;
        }
        long newLen = VideoComposer.lengthUs(sg, idx == 0);
        if (newLen != oldLen) {
            remapScale(cum, oldLen, newLen);
        }
        rebuild(cum / 1000, sn);
    }

    private void transDialog(final int idx) {
        if (busy || idx <= 0 || idx >= pieces.size()) {
            return;
        }
        final VideoComposer.Seg sg = pieces.get(idx).s;
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(C_CARD, 20));
        box.setPadding(dp(20), dp(20), dp(20), dp(16));
        box.addView(text("Transizione", 18, R.color.text, true));
        final ScrollView sv = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        sv.addView(body, new ViewGroup.LayoutParams(MATCH, WRAP));
        box.addView(sv, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        final int[] type = {sg.trans};
        final float[] vals = sg.trans > 0 ? sg.tp.clone() : VideoComposer.defaults(1);
        if (sg.trans <= 0) {
            java.util.Arrays.fill(vals, 0f);
        }
        final TextView[] chips = new TextView[VideoComposer.TRANS_NAMES.length];
        final TextView durText = text("", 13, R.color.text, true);
        final SeekBar durBar = new SeekBar(this);
        final LinearLayout paramBox = new LinearLayout(this);
        paramBox.setOrientation(LinearLayout.VERTICAL);

        TextView tl0 = text("Tipo", 13, R.color.text_dim, false);
        tl0.setPadding(0, dp(12), 0, 0);
        body.addView(tl0);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout line = null;
        for (int i = 0; i < chips.length; i++) {
            final int ti = i;
            if (i % 2 == 0) {
                line = new LinearLayout(this);
                grid.addView(line, lp(MATCH, WRAP, 0, 8));
            }
            chips[i] = Ui.chip(this, VideoComposer.TRANS_NAMES[i]);
            line.addView(chips[i], lp(0, dp(Ui.H_CHIP), i % 2 == 0 ? 0 : 8, 0, 1f));
            chips[i].setOnClickListener(v -> {
                if (type[0] == ti) {
                    return;
                }
                type[0] = ti;
                float[] df = VideoComposer.defaults(ti);
                System.arraycopy(df, 0, vals, 0, 4);
                for (int j = 0; j < chips.length; j++) {
                    Ui.styleChip(this, chips[j], j == ti);
                }
                buildTransParams(paramBox, ti, vals, durBar);
                durText.setVisibility(ti > 0 ? View.VISIBLE : View.GONE);
                durBar.setVisibility(ti > 0 ? View.VISIBLE : View.GONE);
            });
        }
        body.addView(grid, lp(MATCH, WRAP, 0, 2));

        body.addView(durText, lp(MATCH, WRAP, 0, 16));
        durBar.setMax(27);
        durBar.setProgressTintList(ColorStateList.valueOf(C_ACCENT));
        durBar.setThumbTintList(ColorStateList.valueOf(C_ACCENT));
        int cur = sg.trans > 0 ? (int) Math.max(0, Math.min(27, Math.round(sg.transUs / 100000.0) - 3)) : 3;
        durBar.setProgress(cur);
        durText.setText(String.format(Locale.US, "Durata: %.1f s", (cur + 3) / 10.0));
        durBar.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                durText.setText(String.format(Locale.US, "Durata: %.1f s", (p + 3) / 10.0));
                // i tempi dei parametri sono in frazioni della durata: aggiorna le scritte
                refreshTransTimes(paramBox, (p + 3) / 10f);
            }
        });
        body.addView(durBar, lp(MATCH, WRAP, 0, 4));
        body.addView(paramBox, new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView hint = text("La transizione si aggiunge alla durata del video: il fotogramma finale della clip "
                + "precedente e quello iniziale della successiva restano fermi durante l'effetto.", 12,
                R.color.text_dim, false);
        body.addView(hint, lp(MATCH, WRAP, 0, 14));

        for (int j = 0; j < chips.length; j++) {
            Ui.styleChip(this, chips[j], j == type[0]);
        }
        durText.setVisibility(type[0] > 0 ? View.VISIBLE : View.GONE);
        durBar.setVisibility(type[0] > 0 ? View.VISIBLE : View.GONE);
        buildTransParams(paramBox, type[0], vals, durBar);

        LinearLayout br = new LinearLayout(this);
        br.addView(btn("Annulla", C_CARD2, C_TEXT, v -> d.dismiss()), lp(0, dp(46), 0, 0, 1f));
        br.addView(btn("Applica", C_ACCENT, Color.BLACK, v -> {
            d.dismiss();
            setTrans(idx, type[0], (durBar.getProgress() + 3) * 100000L, vals);
        }), lp(0, dp(46), 8, 0, 1f));
        box.addView(br, lp(MATCH, WRAP, 0, 14));
        d.setContentView(box);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            w.setDimAmount(0.6f);
            int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.88f);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.94f), maxH);
        }
        d.show();
    }

    private final java.util.List<Object[]> timeLabels = new ArrayList<>();

    /** Costruisce i comandi dei parametri della transizione scelta. */
    private void buildTransParams(LinearLayout box, int type, final float[] vals, SeekBar durBar) {
        box.removeAllViews();
        timeLabels.clear();
        VideoComposer.Param[] ps = VideoComposer.params(type);
        if (ps.length == 0) {
            return;
        }
        TextView t = text("Personalizza", 13, R.color.text_dim, false);
        t.setPadding(0, dp(18), 0, 0);
        box.addView(t);
        for (int i = 0; i < ps.length; i++) {
            final int pi = i;
            final VideoComposer.Param pr = ps[i];
            final TextView lab = text("", 14, R.color.text, true);
            lab.setPadding(0, dp(14), 0, 0);
            box.addView(lab);
            if (pr.hint != null) {
                box.addView(text(pr.hint, 11, R.color.text_dim, false));
            }
            if (pr.kind == VideoComposer.Param.CHOICE) {
                lab.setText(pr.label);
                final TextView[] cc = new TextView[pr.choices.length];
                LinearLayout row = null;
                LinearLayout col = new LinearLayout(this);
                col.setOrientation(LinearLayout.VERTICAL);
                for (int k = 0; k < cc.length; k++) {
                    final int ki = k;
                    if (k % 2 == 0) {
                        row = new LinearLayout(this);
                        col.addView(row, lp(MATCH, WRAP, 0, 6));
                    }
                    cc[k] = Ui.chip(this, pr.choices[k]);
                    cc[k].setTextSize(12);
                    Ui.styleChip(this, cc[k], Math.round(vals[pi]) == k);
                    cc[k].setOnClickListener(v -> {
                        vals[pi] = ki;
                        for (int m = 0; m < cc.length; m++) {
                            Ui.styleChip(this, cc[m], m == ki);
                        }
                    });
                    row.addView(cc[k], lp(0, dp(Ui.H_CHIP), k % 2 == 0 ? 0 : 6, 0, 1f));
                }
                box.addView(col, new LinearLayout.LayoutParams(MATCH, WRAP));
                continue;
            }
            final SeekBar sb = new SeekBar(this);
            sb.setProgressTintList(ColorStateList.valueOf(C_ACCENT));
            sb.setThumbTintList(ColorStateList.valueOf(C_ACCENT));
            if (pr.kind == VideoComposer.Param.COUNT) {
                sb.setMax((int) (pr.max - pr.min));
                sb.setProgress(Math.round(vals[pi] - pr.min));
            } else {
                sb.setMax(100);
                sb.setProgress(Math.round(vals[pi] * 100));
            }
            final Runnable upd = () -> {
                if (pr.kind == VideoComposer.Param.COUNT) {
                    lab.setText(pr.label + ": " + Math.round(vals[pi]));
                } else if (pr.kind == VideoComposer.Param.TIME) {
                    float dur = (durBar.getProgress() + 3) / 10f;
                    lab.setText(pr.label + ": " + String.format(Locale.US, "%.1f s (%d%%)", vals[pi] * dur,
                            Math.round(vals[pi] * 100)));
                } else {
                    lab.setText(pr.label + ": " + Math.round(vals[pi] * 100) + "%");
                }
            };
            sb.setOnSeekBarChangeListener(new SimpleSeek() {
                @Override
                public void onProgressChanged(SeekBar s2, int p, boolean user) {
                    vals[pi] = pr.kind == VideoComposer.Param.COUNT ? pr.min + p : p / 100f;
                    upd.run();
                }
            });
            upd.run();
            box.addView(sb, lp(MATCH, WRAP, 0, 2));
            if (pr.kind == VideoComposer.Param.TIME) {
                timeLabels.add(new Object[]{upd});
            }
        }
    }

    private void refreshTransTimes(LinearLayout box, float durSec) {
        for (Object[] o : timeLabels) {
            ((Runnable) o[0]).run();
        }
    }



    // ------------------------------------------------------------------ ruota e ritaglia

    private static final String[] CROP_NAMES = {"Originale", "1:1", "4:3", "3:4", "16:9", "9:16", "3:2", "2:3",
            "4:5", "5:4", "21:9"};
    private static final float[] CROP_RATIOS = {0f, 1f, 4f / 3f, 3f / 4f, 16f / 9f, 9f / 16f, 3f / 2f, 2f / 3f,
            4f / 5f, 5f / 4f, 21f / 9f};

    private void cropDialog() {
        if (busy || videoUri == null || fullVw <= 0 || fullVh <= 0) {
            return;
        }
        final int rot0 = extraRot;
        final int[] rr = {extraRot};
        final android.graphics.Bitmap[] base = {null};   // fotogramma come appare ora (rotazione rot0)
        final long at = timeline.pos;
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(C_CARD, 20));
        box.setPadding(dp(20), dp(20), dp(20), dp(16));
        box.addView(text("Ruota e ritaglia", 18, R.color.text, true));

        ScrollView sv = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        sv.addView(body, new ViewGroup.LayoutParams(MATCH, WRAP));
        box.addView(sv, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        final CropView cv = new CropView(this);
        cv.setAspect(fullVw / (float) fullVh);
        TextView fl = text("Fotogramma corrente  " + FxDialog.fmt(at), 12, R.color.text_dim, false);
        fl.setPadding(0, dp(10), 0, dp(6));
        body.addView(fl);
        body.addView(cv, new LinearLayout.LayoutParams(MATCH, WRAP));
        final TextView info = text("", 12, R.color.accent, true);
        info.setGravity(Gravity.CENTER);
        info.setPadding(0, dp(8), 0, 0);
        body.addView(info, new LinearLayout.LayoutParams(MATCH, WRAP));

        // frame: prima da quello che si vede, altrimenti dal file
        int gw = fullVw >= fullVh ? 720 : Math.max(2, Math.round(720f * fullVw / fullVh));
        int gh = fullVw >= fullVh ? Math.max(2, Math.round(720f * fullVh / fullVw)) : 720;
        android.graphics.Bitmap g0 = videoView.grabFull(gw, gh);
        if (g0 != null) {
            base[0] = g0;
            cv.setBitmap(g0);
        } else {
            final Uri vu = videoUri;
            new Thread(() -> {
                android.graphics.Bitmap b = null;
                MediaMetadataRetriever mr = new MediaMetadataRetriever();
                try {
                    mr.setDataSource(this, vu);
                    b = mr.getScaledFrameAtTime(Math.max(0, at * 1000), MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            720, 720);
                } catch (Exception ignored) {
                } finally {
                    try {
                        mr.release();
                    } catch (Exception ignored) {
                    }
                }
                if (b != null && rot0 != 0) {
                    android.graphics.Matrix m = new android.graphics.Matrix();
                    m.postRotate(rot0);
                    b = android.graphics.Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
                }
                final android.graphics.Bitmap fb2 = b;
                runOnUiThread(() -> {
                    if (fb2 != null && d.isShowing()) {
                        base[0] = fb2;
                        cv.setBitmap(fb2);
                    }
                });
            }).start();
        }

        // ---- formato
        LinearLayout secF = section(body, "Formato del ritaglio");
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(this);
        hs.addView(chipRow);
        secF.addView(hs, new LinearLayout.LayoutParams(MATCH, WRAP));
        final TextView[] chips = new TextView[CROP_NAMES.length];
        final int[] sel = {0};
        final Runnable[] upd = new Runnable[1];
        // formato attuale: se corrisponde a uno dei formati lo si seleziona
        float[] initRect = (crop != null) ? crop.clone() : null;
        if (initRect != null) {
            float pr = (initRect[2] * fullVw) / (initRect[3] * fullVh);
            float best = 0.02f;
            for (int i = 1; i < CROP_RATIOS.length; i++) {
                float dd = Math.abs(pr / CROP_RATIOS[i] - 1f);
                if (dd < best) {
                    best = dd;
                    sel[0] = i;
                }
            }
            if (sel[0] == 0) {
                initRect = null; // formato non standard: si riparte da Originale
            }
        }
        for (int i = 0; i < CROP_NAMES.length; i++) {
            final int ci = i;
            TextView t = optChip(CROP_NAMES[i]);
            chips[i] = t;
            t.setOnClickListener(v -> {
                sel[0] = ci;
                cv.setRatio(CROP_RATIOS[ci]);
                cv.recenter();
                if (upd[0] != null) {
                    upd[0].run();
                }
            });
            chipRow.addView(t, lp(WRAP, WRAP, i == 0 ? 0 : 6, 0));
        }
        final SeekBar sizeBar = seek(new SimpleSeek() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                if (user) {
                    cv.setFrac(0.1f + p / 100f);
                    if (upd[0] != null) {
                        upd[0].run();
                    }
                }
            }
        });
        sizeBar.setMax(90);
        sizeBar.setProgress(90);
        secF.addView(text("Dimensione della cornice", 12, R.color.text_dim, false), lp(MATCH, WRAP, 0, 10));
        secF.addView(sizeBar, new LinearLayout.LayoutParams(MATCH, WRAP));

        // ---- rotazione
        LinearLayout secR = section(body, "Rotazione");
        LinearLayout rr1 = new LinearLayout(this);
        final TextView rotL = text("", 14, R.color.accent, true);
        rotL.setGravity(Gravity.CENTER_VERTICAL);
        rr1.setGravity(Gravity.CENTER_VERTICAL);
        rr1.addView(rotL, new LinearLayout.LayoutParams(0, WRAP, 1f));
        final Runnable[] turn = new Runnable[1];
        final int[] dir = {0};
        rr1.addView(btn("↺", C_BTN_ON_CARD, C_ACCENT, v -> {
            dir[0] = -90;
            turn[0].run();
        }), new LinearLayout.LayoutParams(dp(Ui.ICON_W + 8), dp(Ui.ICON_H)));
        rr1.addView(btn("↻", C_BTN_ON_CARD, C_ACCENT, v -> {
            dir[0] = 90;
            turn[0].run();
        }), lp(dp(Ui.ICON_W + 8), dp(Ui.ICON_H), 8, 0));
        secR.addView(rr1, new LinearLayout.LayoutParams(MATCH, WRAP));

        upd[0] = () -> {
            for (int i = 0; i < chips.length; i++) {
                styleOpt(chips[i], i == sel[0]);
            }
            boolean sw = ((rr[0] - rot0 + 360) % 180) != 0;
            int bw = sw ? fullVh : fullVw, bh = sw ? fullVw : fullVh;
            float[] r = cv.rect();
            if (r == null) {
                info.setText("Nessun ritaglio  ·  " + bw + "×" + bh + " px");
            } else {
                info.setText("Risultato  " + CROP_NAMES[sel[0]] + "  ·  " + (Math.round(r[2] * bw) & ~1) + "×"
                        + (Math.round(r[3] * bh) & ~1) + " px");
            }
            rotL.setText(rr[0] + "° in senso orario");
            sizeBar.setEnabled(r != null);
            sizeBar.setAlpha(r != null ? 1f : 0.4f);
        };
        turn[0] = () -> {
            android.graphics.Bitmap b = base[0];
            rr[0] = ((rr[0] + dir[0]) % 360 + 360) % 360;
            int delta = ((rr[0] - rot0) % 360 + 360) % 360;
            if (b != null) {
                if (delta != 0) {
                    android.graphics.Matrix m = new android.graphics.Matrix();
                    m.postRotate(delta);
                    cv.setBitmap(android.graphics.Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true));
                } else {
                    cv.setBitmap(b);
                }
            } else {
                boolean sw = delta == 90 || delta == 270;
                cv.setAspect(sw ? fullVh / (float) fullVw : fullVw / (float) fullVh);
            }
            cv.recenter();
            upd[0].run();
        };
        cv.setOnChange(() -> {
            if (upd[0] != null) {
                upd[0].run();
            }
        });
        cv.setRatio(CROP_RATIOS[sel[0]]);
        if (initRect != null) {
            cv.setRect(initRect);
            sizeBar.setProgress(Math.round((cv.getFrac() - 0.1f) * 100));
        }
        upd[0].run();

        LinearLayout br = new LinearLayout(this);
        br.addView(btn("Ripristina", C_CARD2, C_TEXT, v -> {
            rr[0] = rot0;
            sel[0] = 0;
            dir[0] = 0;
            if (base[0] != null) {
                cv.setBitmap(base[0]);
            } else {
                cv.setAspect(fullVw / (float) fullVh);
            }
            cv.setRatio(0f);
            cv.setFrac(1f);
            sizeBar.setProgress(90);
            cv.recenter();
            upd[0].run();
        }), lp(0, dp(46), 0, 0, 1f));
        br.addView(btn("Annulla", C_CARD2, C_TEXT, v -> d.dismiss()), lp(0, dp(46), 6, 0, 1f));
        br.addView(btn("Applica", C_ACCENT, Color.BLACK, v -> {
            float[] r = cv.rect();
            d.dismiss();
            if (rr[0] == rot0) {
                remapForCrop(crop, r);
            }
            extraRot = rr[0];
            crop = r;
            applyRotation();
            refreshFx();
        }), lp(0, dp(46), 6, 0, 1f));
        box.addView(br, lp(MATCH, WRAP, 0, 14));
        d.setContentView(box);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            w.setDimAmount(0.6f);
            int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.92f);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.94f), maxH);
        }
        d.show();
    }

    /**
     * Il ritaglio cambia: testi e punto dello zoom restano sullo stesso punto del video (se escono dalla
     * nuova inquadratura si fermano al bordo) e i testi mantengono la stessa grandezza sul contenuto.
     */
    private void remapForCrop(float[] from, float[] to) {
        float[] a = from == null ? new float[]{0, 0, 1, 1} : from;
        float[] b = to == null ? new float[]{0, 0, 1, 1} : to;
        for (VideoFx.Item it : fxItems) {
            if (it.isText) {
                it.x = Math.max(0f, Math.min(1f, (it.x * a[2] + a[0] - b[0]) / b[2]));
                it.y = Math.max(0f, Math.min(1f, (it.y * a[3] + a[1] - b[1]) / b[3]));
                it.sizeFrac = Math.max(0.02f, Math.min(0.6f, it.sizeFrac * a[3] / b[3]));
            } else if (it.effect == VideoFx.EFFECT_ZOOM) {
                it.zoom[2] = Math.max(0f, Math.min(1f, (it.zoom[2] * a[2] + a[0] - b[0]) / b[2]));
                it.zoom[3] = Math.max(0f, Math.min(1f, (it.zoom[3] * a[3] + a[1] - b[1]) / b[3]));
            }
        }
    }

    private void rotate(int delta) {
        if (videoUri == null) {
            return;
        }
        extraRot = ((extraRot + delta) % 360 + 360) % 360;
        applyRotation();
    }

    private void applyRotation() {
        boolean sw = extraRot == 90 || extraRot == 270;
        fullVw = sw ? baseVh : baseVw;
        fullVh = sw ? baseVw : baseVh;
        // effetti, testi e zoom lavorano sul video gia' ritagliato
        dispVw = crop == null ? fullVw : Math.max(2, Math.round(fullVw * crop[2]));
        dispVh = crop == null ? fullVh : Math.max(2, Math.round(fullVh * crop[3]));
        overlay.setVideoSize(dispVw, dispVh);
        videoView.setCrop(crop);
        videoView.setDisplaySize(dispVw, dispVh);
        videoView.setExtraRotation(extraRot);
        timeline.setExtraRot(extraRot);
        if (cropBtn != null) {
            cropBtn.setText(crop != null || extraRot != 0 ? "✂  Ruota e ritaglia  •" : "✂  Ruota e ritaglia");
        }
        if (rotText != null) {
            rotText.setText(extraRot + "°");
        }
    }

    private void addFx(boolean isText) {
        VideoFx.Item n = new VideoFx.Item();
        n.isText = isText;
        editFx(n, false);
    }

    private void editFx(final VideoFx.Item item, final boolean editing) {
        if (videoUri == null) {
            return;
        }
        long cur = timeline.pos;
        FxDialog.show(this, item, editing, videoUri, durMs, cur, dispVw, dispVh, extraRot, crop, new FxDialog.Callback() {
            @Override
            public void onSave(VideoFx.Item saved) {
                if (editing) {
                    int i = fxItems.indexOf(item);
                    if (i >= 0) {
                        fxItems.set(i, saved);
                    }
                } else {
                    fxItems.add(saved);
                }
                sortFx();
                refreshFx();
            }

            @Override
            public void onDelete() {
                fxItems.remove(item);
                refreshFx();
            }
        });
    }

    private void styleQuality() {
        if (!qualOk[quality]) {
            // livello non disponibile su questo telefono: si passa al migliore tra quelli disponibili
            for (int i = quality; i < 4; i++) {
                if (qualOk[i]) {
                    quality = i;
                    break;
                }
            }
        }
        for (int i = 0; i < qualChips.length; i++) {
            Ui.styleChip(this, qualChips[i], i == quality);
            qualChips[i].setAlpha(qualOk[i] ? 1f : 0.35f);
        }
        String[] d = {"Massima: bitrate molto alto, nessuna perdita visibile. File piu' grande.",
                "Alta: simile all'originale.", "Media: file piu' leggero, lieve perdita.",
                "Bassa: file piccolo, qualita' ridotta."};
        String extra = "";
        for (int i = 0; i < 4; i++) {
            if (!qualOk[i]) {
                extra = " I livelli sfumati non sono supportati dal codificatore di questo telefono per un video cosi' grande.";
                break;
            }
        }
        if (qualSize[0] > 0) {
            extra += " Il telefono non codifica questa risoluzione: il video verra' esportato a circa "
                    + qualSize[0] + "x" + qualSize[1] + ".";
        }
        extra += " Se il codificatore si interrompe, l'app riprova da sola con impostazioni piu' prudenti.";
        qualDesc.setText(d[quality] + " Vale quando si usano effetti, testo o stabilizzazione." + extra);
    }

    private void updateQualityVisibility() {
        if (qualBox != null) {
            boolean vis = stabOn || !fxItems.isEmpty();
            qualBox.setVisibility(vis ? View.VISIBLE : View.GONE);
            if (vis && videoUri != null && !videoUri.equals(qualChecked)) {
                qualChecked = videoUri;
                final Uri chk = videoUri;
                new Thread(() -> {
                    final int[] sz = new int[2];
                    final boolean[] ok = VideoStabilizer.levelOk(getApplicationContext(), chk, sz);
                    runOnUiThread(() -> {
                        if (!chk.equals(videoUri)) {
                            return;
                        }
                        qualOk = ok;
                        qualSize = sz;
                        styleQuality();
                    });
                }).start();
            }
        }
    }

    private void sortFx() {
        java.util.Collections.sort(fxItems, (a, b) -> Long.compare(a.startUs, b.startUs));
    }

    private void refreshFx() {
        scheduleAutoSave();
        if (fxList == null) {
            return;
        }
        overlay.refresh();
        timeline.setFx(fxItems);
        updateQualityVisibility();
        fxList.removeAllViews();
        for (final VideoFx.Item it : fxItems) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(round(C_CARD2, 12));
            row.setPadding(dp(12), dp(8), dp(4), dp(8));
            TextView ic = text(it.isText ? "T" : VideoFx.EFFECT_ICONS[it.effect], 18, R.color.accent, true);
            ic.setGravity(Gravity.CENTER);
            row.addView(ic, new LinearLayout.LayoutParams(dp(30), WRAP));
            LinearLayout tx = new LinearLayout(this);
            tx.setOrientation(LinearLayout.VERTICAL);
            tx.addView(text(it.label(), 14, R.color.text, true));
            tx.addView(text(FxDialog.fmt(it.startUs / 1000) + " → " + FxDialog.fmt(it.endUs / 1000), 12,
                    R.color.text_dim, false));
            row.addView(tx, lp(0, WRAP, 8, 0, 1f));
            row.addView(btn("✎", C_CARD2, C_ACCENT, v -> editFx(it, true)), new LinearLayout.LayoutParams(dp(Ui.ICON_W), dp(Ui.ICON_H)));
            row.addView(btn("✕", C_CARD2, C_DANGER, v -> {
                fxItems.remove(it);
                refreshFx();
            }), new LinearLayout.LayoutParams(dp(Ui.ICON_W), dp(Ui.ICON_H)));
            row.setOnClickListener(v -> {
                seekExact(it.startUs / 1000);
                timeline.setPos(it.startUs / 1000);
                overlay.setPos(it.startUs / 1000);
            });
            fxList.addView(row, lp(MATCH, WRAP, 0, 8));
        }
    }

    private void loadVideo(Uri uri) {
        loadVideo(uri, null, null, 0);
    }

    /** Se imgSrc non e' nullo il "video" e' una foto trasformata in clip, usata solo per firstLenMs. */
    private void loadVideo(Uri uri, String imgName, String imgSrc, long firstLenMs) {
        videoUri = uri;
        videoName = imgName != null ? imgName : queryName(uri);
        resultUri = null;
        openBtn.setVisibility(View.GONE);
        status.setText("");
        soundPause();
        cuts.clear();
        fxItems.clear();
        refreshFx();
        markA = markB = -1;
        durMs = 0;
        dispVw = dispVh = fullVw = fullVh = baseVw = baseVh = 0;
        extraRot = 0;
        crop = null;
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        try {
            mr.setDataSource(this, uri);
            try {
                int vw0 = Integer.parseInt(mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                int vh0 = Integer.parseInt(mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                String rr = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                int rot = rr == null ? 0 : Integer.parseInt(rr);
                boolean sw = rot == 90 || rot == 270;
                baseVw = sw ? vh0 : vw0;
                baseVh = sw ? vw0 : vh0;
            } catch (Exception ignored) {
            }
            applyRotation();
            String d = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            durMs = d == null ? 0 : Long.parseLong(d);
        } catch (Exception e) {
            durMs = 0;
        } finally {
            try {
                mr.release();
            } catch (Exception ignored) {
            }
        }
        if (durMs <= 0) {
            Toast.makeText(this, "Questo video non sembra leggibile dal telefono.", Toast.LENGTH_LONG).show();
            editorBox.setVisibility(View.GONE);
            syncLand();
            return;
        }
        origUri = uri;
        autoOk = true;
        origDurMs = durMs;
        if (imgSrc != null && firstLenMs > 0 && firstLenMs < durMs) {
            durMs = firstLenMs;
        }
        origVw = baseVw;
        origVh = baseVh;
        rebuildGen++;
        pieces.clear();
        Piece first = new Piece(new VideoComposer.Seg(uri, 0, durMs * 1000), videoName);
        first.img = imgSrc;
        pieces.add(first);
        if (compFile != null) {
            //noinspection ResultOfMethodCallIgnored
            compFile.delete();
            compFile = null;
        }
        refreshClips();
        emptyBox.setVisibility(View.GONE);
        editorBox.setVisibility(View.VISIBLE);
        syncLand();
        timeline.setDuration(durMs);
        timeline.setPos(0);
        videoView.setDisplaySize(dispVw, dispVh);
        videoView.setVideoURI(uri);
        videoView.seekTo(1);
        playBtn.setText("▶");
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        timeline.loadThumbs(this, uri);
        refreshMarks();
        setProjectName(projectTitle, videoName);
        final Uri du = uri;
        showInfo(1, null);
        showInfo(2, null);
        infoBox.setVisibility(View.VISIBLE);
        resetName();
        new Thread(() -> {
            final String[] d = describe(du);
            runOnUiThread(() -> {
                if (du.equals(videoUri)) {
                    showInfo(1, d);
                }
            });
        }).start();
        status.setText("");
        if (imgSrc != null && durMs < origDurMs) {
            // la durata scelta e' piu' corta del file generato: serve il montaggio
            rebuild(0, snap());
        }
    }

    private void loadSound(Uri uri) {
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        long d = 0;
        try {
            mr.setDataSource(this, uri);
            String s = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            d = s == null ? 0 : Long.parseLong(s);
        } catch (Exception ignored) {
        } finally {
            try {
                mr.release();
            } catch (Exception ignored) {
            }
        }
        if (d <= 0) {
            Toast.makeText(this, "File audio non leggibile.", Toast.LENGTH_LONG).show();
            return;
        }
        stopSoundTest();
        soundUri = uri;
        soundDurMs = d;
        soundStartMs = 0;
        soundPrevMs = 0;
        soundName.setText(queryName(uri) + " (" + fmt(d) + ")");
        soundStartBar.setMax((int) Math.max(1, (d - 1000) / 100));
        soundStartBar.setProgress(0);
        soundBox.setVisibility(View.VISIBLE);
        updateModeAvailability();
        updateTexts();
        preparePrevSound();
        applyVolumes();
    }

    private void clearSound() {
        stopSoundTest();
        soundUri = null;
        soundName.setText("Nessuna");
        soundBox.setVisibility(View.GONE);
        releasePrevSound();
        applyVolumes();
    }

    // ------------------------------------------------------------------------ colonna sonora nell'anteprima

    /** Tempo del video dopo i tagli (ms) corrispondente alla posizione videoMs. */
    private long keptBefore(long videoMs) {
        long t = videoMs;
        for (long[] c : cuts) {
            long b = Math.min(c[1], videoMs);
            if (b > c[0]) {
                t -= b - c[0];
            }
        }
        return Math.max(0, t);
    }

    // ------------------------------------------------------------------------ colonne sonore delle clip

    private static final class ClipPrev {
        Uri uri;
        MediaPlayer mp;
        boolean ready;
    }

    private List<ClipPrev> clipPrev = new ArrayList<>();
    private List<ClipPrev> clipPrevAt = new ArrayList<>();

    private boolean anyClipSound() {
        for (Piece pc : pieces) {
            if (pc.s.snd != null) {
                return true;
            }
        }
        return false;
    }

    /** Colonne sonore delle clip, con i tempi del video montato (microsecondi). */
    private List<VideoProcessor.ClipSound> buildClipSounds() {
        List<VideoProcessor.ClipSound> res = new ArrayList<>();
        long cum = 0;
        for (int i = 0; i < pieces.size(); i++) {
            VideoComposer.Seg sg = pieces.get(i).s;
            long st = cum + (i > 0 && sg.trans > 0 ? sg.transUs : 0);
            long body = sg.bodyUs();
            if (sg.snd != null) {
                VideoProcessor.ClipSound c = new VideoProcessor.ClipSound();
                c.uri = sg.snd;
                c.srcUs = sg.sndStartUs;
                c.t0 = st;
                c.t1 = st + body;
                c.elapsed0 = 0;
                c.remain0 = body;
                c.fadeInUs = sg.sndFadeInUs;
                c.fadeOutUs = sg.sndFadeOutUs;
                c.curve = sg.sndCurve;
                c.mode = sg.sndMode;
                res.add(c);
            }
            cum += VideoComposer.lengthUs(sg, i == 0);
        }
        return res;
    }

    /** Indice della clip con colonna sonora che suona al momento videoMs (tempo del video montato), o -1. */
    private int activeClipSound(long videoMs) {
        if (pieces.isEmpty()) {
            return -1;
        }
        long t = videoMs * 1000, cum = 0;
        for (int i = 0; i < pieces.size(); i++) {
            VideoComposer.Seg sg = pieces.get(i).s;
            long st = cum + (i > 0 && sg.trans > 0 ? sg.transUs : 0);
            if (sg.snd != null && t >= st && t < st + sg.bodyUs()) {
                return i;
            }
            cum += VideoComposer.lengthUs(sg, i == 0);
        }
        return -1;
    }

    private void syncClipPrev() {
        List<ClipPrev> old = new ArrayList<>(clipPrev);
        List<ClipPrev> all = new ArrayList<>();
        List<ClipPrev> at = new ArrayList<>();
        for (Piece pc : pieces) {
            Uri u = pc.s.snd;
            ClipPrev found = null;
            if (u != null) {
                for (ClipPrev c : old) {
                    if (c.uri.equals(u)) {
                        found = c;
                        break;
                    }
                }
                if (found != null) {
                    old.remove(found);
                } else {
                    found = newClipPrev(u);
                }
                if (found != null) {
                    all.add(found);
                }
            }
            at.add(found);
        }
        for (ClipPrev c : old) {
            releaseClipPrev(c);
        }
        clipPrev = all;
        clipPrevAt = at;
    }

    private ClipPrev newClipPrev(Uri u) {
        final ClipPrev c = new ClipPrev();
        c.uri = u;
        try {
            final MediaPlayer m = new MediaPlayer();
            c.mp = m;
            m.setDataSource(this, u);
            m.setOnErrorListener((mp, what, extra) -> true);
            m.setOnPreparedListener(mp -> c.ready = true);
            m.prepareAsync();
            return c;
        } catch (Exception e) {
            releaseClipPrev(c);
            return null;
        }
    }

    private void releaseClipPrev(ClipPrev c) {
        c.ready = false;
        if (c.mp != null) {
            try {
                c.mp.release();
            } catch (Exception ignored) {
            }
            c.mp = null;
        }
    }

    private void releaseAllClipPrev() {
        for (ClipPrev c : clipPrev) {
            releaseClipPrev(c);
        }
        clipPrev = new ArrayList<>();
        clipPrevAt = new ArrayList<>();
    }

    private void pauseClipPrev() {
        for (ClipPrev c : clipPrev) {
            try {
                if (c.mp != null && c.ready && c.mp.isPlaying()) {
                    c.mp.pause();
                }
            } catch (Exception ignored) {
            }
        }
    }

    /** Durante la riproduzione fa suonare, al posto giusto e con le dissolvenze, le colonne sonore delle clip. */
    private void clipSoundTick(long videoMs, boolean playing) {
        if (!anyClipSound() && clipPrev.isEmpty()) {
            return;
        }
        syncClipPrev();
        long t = videoMs * 1000, cum = 0;
        for (int i = 0; i < pieces.size(); i++) {
            VideoComposer.Seg sg = pieces.get(i).s;
            long st = cum + (i > 0 && sg.trans > 0 ? sg.transUs : 0);
            long body = sg.bodyUs();
            cum += VideoComposer.lengthUs(sg, i == 0);
            ClipPrev c = i < clipPrevAt.size() ? clipPrevAt.get(i) : null;
            if (c == null || c.mp == null || !c.ready) {
                continue;
            }
            try {
                boolean inside = playing && t >= st && t < st + body;
                long want = (sg.sndStartUs + (t - st)) / 1000;
                if (inside && want < sg.sndDurUs / 1000) {
                    float g = 1f;
                    long el = t - st, re = st + body - t;
                    if (sg.sndFadeInUs > 0 && el < sg.sndFadeInUs) {
                        g *= VideoProcessor.shape(el / (float) sg.sndFadeInUs, sg.sndCurve);
                    }
                    if (sg.sndFadeOutUs > 0 && re < sg.sndFadeOutUs) {
                        g *= VideoProcessor.shape(re / (float) sg.sndFadeOutUs, sg.sndCurve);
                    }
                    c.mp.setVolume(g, g);
                    if (!c.mp.isPlaying()) {
                        c.mp.seekTo((int) want, MediaPlayer.SEEK_CLOSEST);
                        c.mp.start();
                    } else if (Math.abs(c.mp.getCurrentPosition() - want) > 350) {
                        c.mp.seekTo((int) want, MediaPlayer.SEEK_CLOSEST);
                    }
                } else if (c.mp.isPlaying()) {
                    c.mp.pause();
                }
            } catch (Exception ignored) {
            }
        }
    }

    /** Volumi dell'anteprima: come nel file esportato (originale muto, normale o abbassato; colonna sonora piena). */
    private void applyVolumes() {
        long vms = videoView != null && videoView.isPlaying() ? videoView.getCurrentPosition()
                : (timeline == null ? 0 : timeline.pos);
        int ac = activeClipSound(vms);
        int mode = ac >= 0 ? pieces.get(ac).s.sndMode : -1;
        float g = 0f;
        if (keepAudio && mode != 2) {
            float base = Math.min(1f, origVol);
            if (soundUri == null) {
                g = base;
            } else if (mix) {
                g = Math.min(1f, origVol * (float) Math.pow(10.0, -dbDown / 20.0));
            }
        }
        try {
            if (videoPlayer != null) {
                videoPlayer.setVolume(g, g);
            }
            if (prevSound != null && prevSoundReady) {
                float sg = mode >= 1 ? 0f : soundGain(vms);
                prevSound.setVolume(sg, sg);
            }
        } catch (Exception ignored) {
        }
    }

    /** Volume della colonna sonora nel punto videoMs, con dissolvenza in entrata e in uscita. */
    private float soundGain(long videoMs) {
        if (soundFadeInMs <= 0 && soundFadeOutMs <= 0) {
            return 1f;
        }
        long t = keptBefore(videoMs), tot = keptTotal();
        float g = 1f;
        if (soundFadeInMs > 0 && t < soundFadeInMs) {
            g *= fadeShape(t / (float) soundFadeInMs);
        }
        if (soundFadeOutMs > 0 && t > tot - soundFadeOutMs) {
            g *= fadeShape((tot - t) / (float) soundFadeOutMs);
        }
        return g;
    }

    private float fadeShape(float x) {
        x = Math.max(0f, Math.min(1f, x));
        return soundFadeCurve == 0 ? x : x * x * (3 - 2 * x);
    }

    private void styleCurve() {
        if (curveChips == null) {
            return;
        }
        for (int i = 0; i < 2; i++) {
            Ui.styleChip(this, curveChips[i], soundFadeCurve == i);
        }
    }

    /** Il punto raggiunto dall'ascolto (o dalla barra) diventa l'inizio della colonna sonora. */
    private void setSoundStartHere() {
        if (soundUri == null) {
            return;
        }
        long pos = soundPrevMs;
        if (soundPlayer != null && soundTestReady) {
            try {
                pos = soundPlayer.getCurrentPosition();
            } catch (Exception ignored) {
            }
        }
        soundStartMs = Math.max(0, Math.min(pos, Math.max(0, soundDurMs - 1000)));
        updateTexts();
        soundSeek(timeline == null ? 0 : timeline.pos);
        Toast.makeText(this, "La colonna sonora parte da " + fmt(soundStartMs), Toast.LENGTH_SHORT).show();
    }

    private void preparePrevSound() {
        releasePrevSound();
        if (soundUri == null) {
            return;
        }
        try {
            final MediaPlayer m = new MediaPlayer();
            m.setDataSource(this, soundUri);
            m.setOnErrorListener((mp, what, extra) -> true);
            m.setOnPreparedListener(mp -> {
                if (prevSound != mp) {
                    return;
                }
                prevSoundReady = true;
                applyVolumes();
                if (videoUri != null && videoView.isPlaying()) {
                    soundPlay(videoView.getCurrentPosition());
                }
            });
            prevSound = m;
            m.prepareAsync();
        } catch (Exception e) {
            releasePrevSound();
        }
    }

    private void releasePrevSound() {
        prevSoundReady = false;
        if (prevSound != null) {
            try {
                prevSound.release();
            } catch (Exception ignored) {
            }
            prevSound = null;
        }
    }

    private void soundPlay(long videoMs) {
        stopSoundTest();
        if (prevSound == null || !prevSoundReady) {
            return;
        }
        long t = soundStartMs + keptBefore(videoMs);
        try {
            if (t >= soundDurMs) {
                if (prevSound.isPlaying()) {
                    prevSound.pause();
                }
                return;
            }
            prevSound.seekTo((int) t, MediaPlayer.SEEK_CLOSEST);
            prevSound.start();
        } catch (Exception ignored) {
        }
    }

    private void soundPause() {
        pauseClipPrev();
        try {
            if (prevSound != null && prevSoundReady && prevSound.isPlaying()) {
                prevSound.pause();
            }
        } catch (Exception ignored) {
        }
    }

    /** Il video e' stato spostato: porta la colonna sonora nel punto giusto. */
    private void soundSeek(long videoMs) {
        if (prevSound == null || !prevSoundReady) {
            return;
        }
        long t = soundStartMs + keptBefore(videoMs);
        try {
            boolean playing = prevSound.isPlaying();
            if (playing && Math.abs(prevSound.getCurrentPosition() - t) < 200) {
                return;
            }
            if (t >= soundDurMs) {
                if (playing) {
                    prevSound.pause();
                }
                return;
            }
            prevSound.seekTo((int) t, MediaPlayer.SEEK_CLOSEST);
            if (videoView != null && videoView.isPlaying() && !playing) {
                prevSound.start();
            }
        } catch (Exception ignored) {
        }
    }

    /** Durante la riproduzione tiene la colonna sonora allineata al video. */
    private void soundDrift(long videoMs) {
        if (prevSound == null || !prevSoundReady) {
            return;
        }
        long t = soundStartMs + keptBefore(videoMs);
        try {
            if (t >= soundDurMs) {
                if (prevSound.isPlaying()) {
                    prevSound.pause();
                }
            } else if (!prevSound.isPlaying()) {
                prevSound.seekTo((int) t, MediaPlayer.SEEK_CLOSEST);
                prevSound.start();
            } else if (Math.abs(prevSound.getCurrentPosition() - t) > 350) {
                prevSound.seekTo((int) t, MediaPlayer.SEEK_CLOSEST);
            }
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------------ riproduzione

    private void markStart() {
        markA = timeline.pos;
        if (markB >= 0 && markB <= markA) {
            markB = -1;
        }
        refreshMarks();
    }

    private void markEnd() {
        markB = timeline.pos;
        if (markA >= 0 && markA >= markB) {
            markA = -1;
        }
        refreshMarks();
    }

    private void undoCut() {
        if (!cuts.isEmpty()) {
            cuts.remove(cuts.size() - 1);
            refreshMarks();
        }
    }

    // ------------------------------------------------------------------ tastiera (Bluetooth o USB)

    /** Scorciatoie da tastiera; non sono scritte sui pulsanti, l'elenco e' nella "i" accanto al titolo. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN || videoUri == null || busy || editorBox == null
                || editorBox.getVisibility() != View.VISIBLE) {
            return super.dispatchKeyEvent(e);
        }
        if (getCurrentFocus() instanceof android.widget.EditText) {
            return super.dispatchKeyEvent(e);   // si sta scrivendo (per esempio il nome del file)
        }
        boolean ctrl = e.isCtrlPressed(), shift = e.isShiftPressed();
        boolean rep = e.getRepeatCount() > 0;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_K:
                if (!rep) {
                    togglePlay();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                seekRel(ctrl ? -5000 : shift ? -1000 : -33);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                seekRel(ctrl ? 5000 : shift ? 1000 : 33);
                return true;
            case KeyEvent.KEYCODE_MOVE_HOME:
                seekRel(-durMs);
                return true;
            case KeyEvent.KEYCODE_MOVE_END:
                seekRel(durMs);
                return true;
            case KeyEvent.KEYCODE_ESCAPE:
                if (videoView.isPlaying()) {
                    togglePlay();
                    return true;
                }
                return super.dispatchKeyEvent(e);
            default:
                break;
        }
        if (rep) {
            return super.dispatchKeyEvent(e);
        }
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_I:
                markStart();
                return true;
            case KeyEvent.KEYCODE_O:
                if (ctrl) {
                    pickVideo();
                } else {
                    markEnd();
                }
                return true;
            case KeyEvent.KEYCODE_X:
            case KeyEvent.KEYCODE_FORWARD_DEL:
                addCut();
                return true;
            case KeyEvent.KEYCODE_Z:
                if (ctrl) {
                    undoCut();
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_E:
                if (ctrl) {
                    export();
                } else {
                    addFx(false);
                }
                return true;
            case KeyEvent.KEYCODE_T:
                addFx(true);
                return true;
            case KeyEvent.KEYCODE_C:
                cropDialog();
                return true;
            case KeyEvent.KEYCODE_S:
                if (ctrl) {
                    saveProject();
                    return true;
                }
                break;
            default:
                break;
        }
        return super.dispatchKeyEvent(e);
    }

    private void showKeysDialog() {
        final String[][] rows = {
                {"Spazio  /  K", "Riproduci / pausa"},
                {"←  →", "Un fotogramma indietro / avanti"},
                {"Maiusc + ←  →", "1 secondo indietro / avanti"},
                {"Ctrl + ←  →", "5 secondi indietro / avanti"},
                {"Home  /  End", "All'inizio / alla fine del video"},
                {"Esc", "Ferma la riproduzione"},
                {"I", "Segna l'inizio della selezione"},
                {"O", "Segna la fine della selezione"},
                {"X  /  Canc", "Taglia la selezione"},
                {"Ctrl + Z", "Annulla l'ultimo taglio"},
                {"E", "Aggiungi un effetto"},
                {"T", "Aggiungi un testo"},
                {"C", "Ruota e ritaglia"},
                {"Ctrl + O", "Scegli un altro video"},
                {"Ctrl + S", "Salva il progetto"},
                {"Ctrl + E", "Esporta il video"}};
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(C_CARD, 20));
        box.setPadding(dp(18), dp(18), dp(18), dp(14));
        box.addView(text("Scorciatoie da tastiera", 18, R.color.text, true));
        box.addView(text("Funzionano con una tastiera Bluetooth o USB quando non stai scrivendo in un campo di testo.",
                12, R.color.text_dim, false), lp(MATCH, WRAP, 0, 4));
        ScrollView sv = new ScrollView(this);
        android.widget.TableLayout tbl = new android.widget.TableLayout(this);
        tbl.setColumnShrinkable(1, true);
        for (String[] r : rows) {
            android.widget.TableRow tr = new android.widget.TableRow(this);
            TextView k = text(r[0], 13, R.color.accent, true);
            k.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
            k.setPadding(0, dp(7), dp(14), dp(7));
            tr.addView(k);
            TextView f = text(r[1], 13, R.color.text, false);
            f.setPadding(0, dp(7), 0, dp(7));
            tr.addView(f);
            tbl.addView(tr);
        }
        sv.addView(tbl);
        box.addView(sv, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        box.addView(btn("Chiudi", C_ACCENT, Color.BLACK, v -> d.dismiss()), lp(MATCH, dp(46), 0, 12));
        d.setContentView(box);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            w.setDimAmount(0.6f);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.92f),
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.8f));
        }
        d.show();
    }

    private void togglePlay() {
        if (videoUri == null) {
            return;
        }
        if (videoView.isPlaying()) {
            videoView.pause();
            soundPause();
            playBtn.setText("▶");
        } else {
            long startMs = timeline.pos;
            if (timeline.pos >= durMs - 100) {
                seekExact(0);
                startMs = 0;
            } else if (!skipping) {
                seekExact(timeline.pos);
            }
            videoView.start();
            soundPlay(startMs);
            playBtn.setText("❚❚");
        }
    }

    private void seekRel(long delta) {
        if (videoUri == null) {
            return;
        }
        long base = videoView.isPlaying() && !skipping ? videoView.getCurrentPosition() : timeline.pos;
        long t = Math.max(0, Math.min(durMs, base + delta));
        seekExact(t);
        timeline.setPos(t);
        updateTexts();
    }

    /** Aggiorna il cursore e salta le parti tagliate durante la riproduzione. */
    private volatile boolean skipping = false;

    private void tick() {
        followSoundTest();
        if (videoUri != null && overlay != null) {
            overlay.setPos(timeline.pos);
        }
        if ((soundFadeInMs > 0 || soundFadeOutMs > 0 || anyClipSound()) && videoUri != null
                && videoView.isPlaying()) {
            applyVolumes();
        }
        if (videoUri != null) {
            clipSoundTick(videoView.getCurrentPosition(), videoView.isPlaying() && !skipping);
        }
        if (videoUri == null || !videoView.isPlaying() || skipping) {
            return;
        }
        long p = videoView.getCurrentPosition();
        for (long[] c : cuts) {
            if (p >= c[0] && p < c[1]) {
                if (c[1] >= durMs - 50) {
                    videoView.pause();
                    soundPause();
                    playBtn.setText("▶");
                    p = c[0];
                    seekExact(p);
                } else {
                    p = c[1];
                    seekExact(p);
                }
                break;
            }
        }
        timeline.setPos(p);
        overlay.setPos(p);
        updateTexts();
        soundDrift(p);
    }

    /** Salto preciso (non al fotogramma chiave precedente) con blocco anti-ripetizione. */
    private void seekExact(long ms) {
        soundSeek(ms);
        if (videoPlayer == null) {
            videoView.seekTo((int) ms);
            return;
        }
        skipping = true;
        handler.removeCallbacks(clearSkip);
        handler.postDelayed(clearSkip, 800);   // rete di sicurezza
        try {
            videoPlayer.setOnSeekCompleteListener(mp -> {
                skipping = false;
                handler.removeCallbacks(clearSkip);
            });
            videoPlayer.seekTo((int) ms, MediaPlayer.SEEK_CLOSEST);
        } catch (Exception e) {
            skipping = false;
            videoView.seekTo((int) ms);
        }
    }

    private final Runnable clearSkip = new Runnable() {
        @Override
        public void run() {
            skipping = false;
        }
    };

    /** Durante l'ascolto di prova: cursore e tempo seguono la canzone. */
    private void followSoundTest() {
        if (soundPlayer == null || !soundTestReady) {
            return;
        }
        try {
            int pos = soundPlayer.getCurrentPosition();
            soundPrevMs = pos;
            soundBarSync = true;
            soundStartBar.setProgress(pos / 100);
            soundBarSync = false;
            updateTexts();
        } catch (Exception ignored) {
            soundBarSync = false;
        }
    }

    /** Play / pausa dell'ascolto di prova della colonna sonora. */
    private void toggleSoundTest() {
        if (soundUri == null) {
            return;
        }
        if (soundPlayer != null) {
            if (!soundTestReady) {
                return;
            }
            try {
                if (soundPlayer.isPlaying()) {
                    soundPlayer.pause();
                    soundPrevMs = soundPlayer.getCurrentPosition();
                    soundTestBtn.setText("▶  Ascolta");
                } else {
                    soundPlayer.start();
                    soundTestBtn.setText("❚❚  Pausa");
                }
            } catch (Exception ignored) {
            }
            return;
        }
        if (videoUri != null && videoView.isPlaying()) {
            videoView.pause();
            playBtn.setText("▶");
        }
        soundPause();
        try {
            soundPlayer = new MediaPlayer();
            soundPlayer.setDataSource(this, soundUri);
            soundPlayer.setOnPreparedListener(mp -> {
                mp.seekTo((int) soundPrevMs);
                mp.start();
                soundTestReady = true;
            });
            soundPlayer.setOnCompletionListener(mp -> {
                soundPrevMs = soundStartMs;
                stopSoundTest();
            });
            soundPlayer.prepareAsync();
            soundTestBtn.setText("❚❚  Pausa");
        } catch (Exception e) {
            stopSoundTest();
            Toast.makeText(this, "Impossibile riprodurre l'audio.", Toast.LENGTH_SHORT).show();
        }
    }

    private void stopSoundTest() {
        soundTestReady = false;
        if (soundPlayer != null) {
            try {
                soundPrevMs = soundPlayer.getCurrentPosition();
            } catch (Exception ignored) {
            }
            try {
                soundPlayer.release();
            } catch (Exception ignored) {
            }
            soundPlayer = null;
        }
        if (soundTestBtn != null) {
            soundTestBtn.setText("▶  Ascolta");
        }
        if (soundStartBar != null) {
            soundBarSync = true;
            soundStartBar.setProgress((int) (soundPrevMs / 100));
            soundBarSync = false;
            updateTexts();
        }
    }

    // ------------------------------------------------------------------------ tagli

    private void addCut() {
        if (markA < 0 || markB < 0 || markB <= markA) {
            Toast.makeText(this, "Segna prima Inizio e Fine della parte da tagliare.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        long[] n = {markA, markB};
        // unisce i tagli sovrapposti
        List<long[]> merged = new ArrayList<>();
        for (long[] c : cuts) {
            if (c[1] < n[0] || c[0] > n[1]) {
                merged.add(c);
            } else {
                n[0] = Math.min(n[0], c[0]);
                n[1] = Math.max(n[1], c[1]);
            }
        }
        merged.add(n);
        cuts.clear();
        cuts.addAll(merged);
        if (keptTotal() < 500) {
            cuts.remove(n);
            Toast.makeText(this, "Non puoi tagliare tutto il video.", Toast.LENGTH_SHORT).show();
            return;
        }
        markA = markB = -1;
        refreshMarks();
    }

    /** Mostra "Ripristina" sopra la zona rossa selezionata. */
    private void updateRestoreBtn() {
        if (restoreBtn == null) {
            return;
        }
        if (timeline.selCutA < 0 || timeline.selCutB < 0) {
            restoreSlot.setVisibility(View.GONE);
            return;
        }
        // lo spazio per il pulsante c'e' solo mentre un taglio e' selezionato: sta sopra la timeline, senza coprirla
        restoreSlot.setVisibility(View.VISIBLE);
        timeline.post(() -> {
            int w = timeline.getWidth();
            restoreBtn.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(dp(28), View.MeasureSpec.EXACTLY));
            int bw = restoreBtn.getMeasuredWidth();
            float cx = timeline.cutCenterX();
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) restoreBtn.getLayoutParams();
            lp.leftMargin = Math.max(0, Math.min(Math.max(0, w - bw), Math.round(cx - bw / 2f)));
            lp.topMargin = dp(0);
            restoreBtn.setLayoutParams(lp);
        });
    }

    /** Elimina il taglio selezionato: la parte torna nel video. */
    private void restoreSelectedCut() {
        long a = timeline.selCutA, b = timeline.selCutB;
        for (int i = 0; i < cuts.size(); i++) {
            if (cuts.get(i)[0] == a && cuts.get(i)[1] == b) {
                cuts.remove(i);
                break;
            }
        }
        timeline.clearCutSelection();
        refreshMarks();
        scheduleAutoSave();
    }

    // ---- compattazione: le parti tagliate escono davvero dalla timeline

    private void confirmCompact() {
        if (busy || videoUri == null) {
            return;
        }
        if (cuts.isEmpty()) {
            Toast.makeText(this, "Non ci sono parti tagliate (rosse) da eliminare.", Toast.LENGTH_SHORT).show();
            return;
        }
        long removed = 0;
        for (long[] c : cuts) {
            removed += c[1] - c[0];
        }
        new android.app.AlertDialog.Builder(this).setTitle("Compattare la timeline?")
                .setMessage("Le " + cuts.size() + (cuts.size() == 1 ? " parte tagliata" : " parti tagliate")
                        + " (" + fmt(removed) + " in tutto) vengono eliminate e il video si ricompatta. "
                        + "Poi non potrai più ripristinarle.")
                .setNegativeButton("Annulla", null)
                .setPositiveButton("Compatta", (d, w) -> compact()).show();
    }

    private void compact() {
        if (busy || cuts.isEmpty()) {
            return;
        }
        Snap sn = snap();
        List<long[]> todo = new ArrayList<>();
        for (long[] c : cuts) {
            todo.add(c.clone());
        }
        Collections.sort(todo, (x, y) -> Long.compare(y[0], x[0]));   // dall'ultimo al primo: i tempi prima non cambiano
        long pos = timeline.pos;
        int done = 0;
        for (long[] c : todo) {
            long[] r = removeRange(c[0] * 1000, c[1] * 1000);
            if (r == null) {
                continue;
            }
            pos = mapRem(pos, r[0] / 1000, r[1] / 1000, (r[1] - r[0]) / 1000);
            done++;
        }
        cuts.clear();
        timeline.clearCutSelection();
        if (done == 0) {
            restore(sn);
            refreshMarks();
            Toast.makeText(this, "Niente da compattare.", Toast.LENGTH_SHORT).show();
            return;
        }
        rebuild(pos, sn);
    }

    /** Divide, se serve, il tratto che contiene l'istante t (us) in modo che t diventi un confine fra tratti. */
    private void splitPieceAt(long tUs) {
        long cum = 0;
        for (int i = 0; i < pieces.size(); i++) {
            VideoComposer.Seg sg = pieces.get(i).s;
            long len = VideoComposer.lengthUs(sg, i == 0);
            if (tUs > cum && tUs < cum + len) {
                long trK = (i > 0 && sg.trans > 0) ? sg.transUs : 0;
                long off = tUs - cum - trK;
                long body = sg.bodyUs();
                if (off <= 0 || off >= body) {
                    return;
                }
                long srcLen = sg.endUs - sg.startUs;
                long srcOff = Math.max(1, Math.min(srcLen - 1, Math.round(off * (double) sg.speed)));
                VideoComposer.Seg a = sg.copy(), b = sg.copy();
                if (!sg.reverse) {
                    a.endUs = sg.startUs + srcOff;
                    b.startUs = sg.startUs + srcOff;
                } else {
                    a.startUs = sg.endUs - srcOff;
                    b.endUs = sg.endUs - srcOff;
                }
                b.trans = 0;
                b.transUs = 0;
                if (sg.zoomOn()) {
                    float zm = VideoFx.zoomAt(sg.zoom[0], sg.zoom[1], sg.zoom[4] >= 0.5f, off / (double) body);
                    a.zoom[1] = zm;
                    b.zoom[0] = zm;
                    a.zoom[4] = 0f;
                    b.zoom[4] = 0f;
                }
                if (sg.snd != null) {
                    b.sndStartUs = sg.sndStartUs + off;
                    a.sndFadeOutUs = 0;
                    b.sndFadeInUs = 0;
                }
                Piece opc = pieces.get(i);
                String nm = opc.name;
                pieces.set(i, new Piece(a, nm).meta(opc));
                pieces.add(i + 1, new Piece(b, nm).meta(opc));
                return;
            }
            cum += len;
        }
    }

    /** Porta t (us) sul confine di tratto piu' vicino se e' a meno di 60 ms (evita spezzoni minuscoli). */
    private long snapToBoundary(long tUs) {
        long cum = 0;
        for (int i = 0; i < pieces.size(); i++) {
            long len = VideoComposer.lengthUs(pieces.get(i).s, i == 0);
            long end = cum + len;
            if (Math.abs(tUs - cum) < 60000) {
                return cum;
            }
            if (Math.abs(tUs - end) < 60000) {
                return end;
            }
            cum = end;
        }
        return tUs;
    }

    /**
     * Toglie l'intervallo [aUs, bUs) dai tratti del montaggio e ricompatta fisso/effetti/segni.
     * Restituisce l'intervallo davvero tolto (us) oppure null se non c'era niente da togliere.
     */
    private long[] removeRange(long aUs, long bUs) {
        aUs = Math.max(0, aUs);
        bUs = Math.min(totalUs(), bUs);
        // una transizione non si taglia a meta': l'inizio non entra nella dissolvenza, la fine la porta via per intero
        boolean clearTrans = false;
        long cum = 0;
        for (int i = 0; i < pieces.size(); i++) {
            VideoComposer.Seg sg = pieces.get(i).s;
            long len = VideoComposer.lengthUs(sg, i == 0);
            long trK = (i > 0 && sg.trans > 0) ? sg.transUs : 0;
            if (aUs > cum && aUs < cum + trK) {
                aUs = cum + trK;
            }
            if (bUs > cum && bUs < cum + trK) {
                bUs = cum + trK;
                clearTrans = true;
            }
            cum += len;
        }
        aUs = snapToBoundary(aUs);
        bUs = snapToBoundary(bUs);
        if (bUs - aUs < 20000) {
            return null;
        }
        splitPieceAt(aUs);
        splitPieceAt(bUs);
        // via i tratti che stanno interamente nell'intervallo
        cum = 0;
        List<Piece> keep = new ArrayList<>();
        for (int i = 0; i < pieces.size(); i++) {
            long len = VideoComposer.lengthUs(pieces.get(i).s, i == 0);
            if (cum >= aUs - 500 && cum + len <= bUs + 500) {
                cum += len;
                continue;
            }
            keep.add(pieces.get(i));
            cum += len;
        }
        if (keep.isEmpty()) {
            return null;
        }
        if (clearTrans) {
            // il tratto che segue l'intervallo perde la dissolvenza che era stata portata via
            cum = 0;
            for (int i = 0; i < pieces.size(); i++) {
                VideoComposer.Seg sg = pieces.get(i).s;
                long len = VideoComposer.lengthUs(sg, i == 0);
                if (cum < bUs && cum + len > bUs && i > 0 && sg.trans > 0) {
                    sg.trans = 0;
                    sg.transUs = 0;
                }
                cum += len;
            }
        }
        pieces.clear();
        pieces.addAll(keep);
        if (aUs == 0 && pieces.get(0).s.trans > 0) {
            // il nuovo primo tratto non ha niente prima: la sua transizione sparisce con il resto
            bUs += pieces.get(0).s.transUs;
            pieces.get(0).s.trans = 0;
            pieces.get(0).s.transUs = 0;
        }
        remapRemove(aUs / 1000, bUs / 1000);
        return new long[]{aUs, bUs};
    }

    private long keptTotal() {
        long t = durMs;
        for (long[] c : cuts) {
            t -= c[1] - c[0];
        }
        return t;
    }

    private long[][] keptSegmentsUs() {
        List<long[]> sorted = new ArrayList<>(cuts);
        Collections.sort(sorted, new Comparator<long[]>() {
            @Override
            public int compare(long[] a, long[] b) {
                return Long.compare(a[0], b[0]);
            }
        });
        List<long[]> keep = new ArrayList<>();
        long cur = 0;
        for (long[] c : sorted) {
            if (c[0] > cur) {
                keep.add(new long[]{cur * 1000, c[0] * 1000});
            }
            cur = Math.max(cur, c[1]);
        }
        if (cur < durMs) {
            keep.add(new long[]{cur * 1000, durMs * 1000});
        }
        return keep.toArray(new long[0][]);
    }

    private void refreshMarks() {
        timeline.setCuts(cuts);
        if (tlWrap != null) {
            updateRestoreBtn();
        }
        timeline.setSelection(markA, markB);
        StringBuilder sb = new StringBuilder();
        sb.append("Selezione: ").append(markA < 0 ? "--" : fmt(markA)).append(" → ")
                .append(markB < 0 ? "--" : fmt(markB));
        sb.append("   ·   Tagli: ").append(cuts.size());
        sb.append("   ·   Durata finale: ").append(fmt(keptTotal()));
        markText.setText(sb.toString());
    }

    // ------------------------------------------------------------------------ testi / modi

    private void updateModeAvailability() {
        if (modeMix == null) {
            return;
        }
        modeMix.setEnabled(keepAudio);
        if (!keepAudio && mix) {
            modeGroup.check(2001);
            mix = false;
        }
        boolean showDb = mix && keepAudio;
        dbText.setVisibility(showDb ? View.VISIBLE : View.GONE);
        dbBar.setVisibility(showDb ? View.VISIBLE : View.GONE);
    }

    private void updateTexts() {
        if (timeCur == null || timeTot == null) {
            return;
        }
        timeCur.setText(fmt(timeline == null ? 0 : timeline.pos));
        timeTot.setText(fmt(durMs));
        if (soundStartBar != null) {
            soundStartBar.setMark(soundUri == null ? -1 : soundStartMs / 100);
        }
        if (soundStartText != null) {
            soundStartText.setText("Ascolto: " + fmt(soundPrevMs) + " (su " + fmt(soundDurMs)
                    + ")\nLa colonna sonora parte da: " + fmt(soundStartMs));
        }
        if (fadeInText != null && fadeOutText != null) {
            fadeInText.setText(soundFadeInMs <= 0 ? "Dissolvenza in entrata: nessuna"
                    : "Dissolvenza in entrata: " + String.format(Locale.US, "%.1f", soundFadeInMs / 1000.0) + " s");
            fadeOutText.setText(soundFadeOutMs <= 0 ? "Dissolvenza in uscita: nessuna"
                    : "Dissolvenza in uscita: " + String.format(Locale.US, "%.1f", soundFadeOutMs / 1000.0) + " s");
        }
        if (dbText != null) {
            dbText.setText("Audio originale abbassato di " + dbDown + " dB");
        }
    }

    private static String fmt(long ms) {
        long s = ms / 1000;
        long t = (ms % 1000) / 100;
        return String.format(Locale.US, "%d:%02d.%d", s / 60, s % 60, t);
    }

    // ------------------------------------------------------------------------ salvataggio

    private void styleStab() {
        for (int i = 0; i < 4; i++) {
            Ui.styleChip(this, stabChips[i], stabPreset == i);
        }
        stabZoomText.setText("Zoom massimo per i bordi: " + stabZoom + "%");
    }

    private void export() {
        if (busy || videoUri == null) {
            return;
        }
        busy = true;
        cancelExport = false;
        cancelBtn.setEnabled(true);
        cancelBtn.setVisibility(View.VISIBLE);
        stopSoundTest();
        videoView.pause();
        playBtn.setText("▶");
        exportBtn.setEnabled(false);
        openBtn.setVisibility(View.GONE);
        showInfo(2, null);
        final String fileName = chosenName() + ".mp4";
        progress.setProgress(0);
        progress.setVisibility(View.VISIBLE);

        final VideoProcessor.Options o = new VideoProcessor.Options();
        o.video = videoUri;
        // con piu' clip, per il salvataggio il montaggio viene rifatto alla risoluzione piena
        final boolean multi = !(pieces.size() == 1 && pieces.get(0).s.uri.equals(origUri)
                && pieces.get(0).s.startUs == 0 && pieces.get(0).s.endUs == origDurMs * 1000 && pieces.get(0).s.isPlain());
        final List<VideoComposer.Seg> exSegs = new ArrayList<>();
        for (Piece pc : pieces) {
            exSegs.add(pc.s.copy());
        }
        final int fullSide = Math.min(1920, Math.max(origVw, origVh));
        final boolean needFull = multi && fullSide > PROXY_SIDE;
        o.keep = keptSegmentsUs();
        o.fx = new java.util.ArrayList<>(fxItems);
        o.quality = quality;
        o.extraRot = extraRot;
        o.crop = crop == null ? null : crop.clone();
        o.keepAudio = keepAudio;
        o.origVol = origVol;
        o.clips = buildClipSounds();
        o.sound = soundUri;
        o.soundStartUs = soundStartMs * 1000;
        o.soundFadeInUs = soundFadeInMs * 1000;
        o.soundFadeOutUs = soundFadeOutMs * 1000;
        o.soundFadeCurve = soundFadeCurve;
        o.mix = mix && keepAudio;
        o.originalDb = -dbDown;
        if (stabOn) {
            VideoStabilizer.Params sp = new VideoStabilizer.Params();
            sp.sigmaSec = new float[]{0.25f, 0.6f, 1.2f, 4f}[stabPreset];
            sp.fixRoll = stabRoll;
            sp.accurate = stabAccurate;
            sp.maxZoom = stabZoom / 100f;
            o.stab = sp;
        }

        new Thread(new Runnable() {
            @Override
            public void run() {
                ContentResolver cr = getContentResolver();
                Uri uri = null;
                ParcelFileDescriptor pfd = null;
                File fullFile = null;
                boolean ok = false;
                try {
                    String name = fileName;
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
                    v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                    v.put(MediaStore.Video.Media.RELATIVE_PATH,
                            Environment.DIRECTORY_MOVIES + "/MamoTools");
                    v.put(MediaStore.Video.Media.IS_PENDING, 1);
                    uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
                    if (uri == null) {
                        throw new java.io.IOException("impossibile creare il file in Galleria");
                    }
                    pfd = cr.openFileDescriptor(uri, "rw");
                    if (pfd == null) {
                        throw new java.io.IOException("impossibile scrivere il file");
                    }
                    final int share = needFull ? 35 : 0;
                    if (needFull) {
                        fullFile = new File(getCacheDir(), "clips_full.mp4");
                        int[] wh = VideoComposer.fitSize(origVw, origVh, fullSide);
                        VideoComposer.compose(VideoEditorActivity.this, exSegs, fullFile, getCacheDir(),
                                wh[0], wh[1], Math.max(4000000, wh[0] * wh[1] * 8),
                                new VideoProcessor.Progress() {
                                    @Override
                                    public void onProgress(final String stage, final int pct) {
                                        if (cancelExport) {
                                            throw new IllegalStateException("annullata");
                                        }
                                        runOnUiThread(() -> {
                                            status.setText(stage);
                                            progress.setProgress(pct * share / 100);
                                        });
                                    }
                                });
                        o.video = Uri.fromFile(fullFile);
                    }
                    VideoProcessor.export(VideoEditorActivity.this, o, pfd.getFileDescriptor(),
                            getCacheDir(), new VideoProcessor.Progress() {
                                @Override
                                public void onProgress(final String stage, final int pct) {
                                    if (cancelExport) {
                                        throw new IllegalStateException("annullata");
                                    }
                                    runOnUiThread(new Runnable() {
                                        @Override
                                        public void run() {
                                            status.setText(stage);
                                            progress.setProgress(share + pct * (100 - share) / 100);
                                        }
                                    });
                                }
                            });
                    pfd.close();
                    pfd = null;
                    ContentValues u = new ContentValues();
                    u.put(MediaStore.Video.Media.IS_PENDING, 0);
                    cr.update(uri, u, null, null);
                    ok = true;
                    exportDone(uri, null);
                } catch (OutOfMemoryError oom) {
                    exportDone(null, "Memoria insufficiente per elaborare questo video.");
                } catch (Throwable t) {
                    String m = t.getMessage();
                    if (cancelExport) {
                        exportDone(null, "Esportazione annullata.");
                        return;
                    }
                    String where = " {" + VideoStabilizer.dbg + "}";
                    StackTraceElement[] stk = t.getStackTrace();
                    for (int si = 0; si < stk.length && si < 3; si++) {
                        where += " [" + stk[si].getClassName().replaceAll("^.*\\.", "") + "." + stk[si].getMethodName()
                                + ":" + stk[si].getLineNumber() + "]";
                    }
                    exportDone(null, "Salvataggio non riuscito"
                            + (m != null && !m.isEmpty() ? ": " + m : " (" + t.getClass().getSimpleName() + ")") + where);
                } finally {
                    if (fullFile != null) {
                        //noinspection ResultOfMethodCallIgnored
                        fullFile.delete();
                    }
                    if (pfd != null) {
                        try {
                            pfd.close();
                        } catch (Exception ignored) {
                        }
                    }
                    if (!ok && uri != null) {
                        cr.delete(uri, null, null);
                    }
                }
            }
        }).start();
    }

    private void exportDone(final Uri uri, final String error) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                busy = false;
                cancelBtn.setVisibility(View.GONE);
                exportBtn.setEnabled(true);
                qualChecked = null;   // l'esportazione puo' aver imparato nuovi limiti del codificatore
                updateQualityVisibility();
                progress.setVisibility(View.GONE);
                if (uri != null) {
                    resultUri = uri;
                    openBtn.setVisibility(View.VISIBLE);
                    status.setText("Fatto! Salvato in Movies/MamoTools come “" + FileUtil.displayName(
                            VideoEditorActivity.this, uri) + "” (lo trovi in Galleria).");
                    new Thread(() -> {
                        final String[] d = describe(uri);
                        runOnUiThread(() -> {
                            if (uri.equals(resultUri)) {
                                showInfo(2, d);
                            }
                        });
                    }).start();
                    resetName();
                } else {
                    status.setText(error);
                }
            }
        });
    }

    private String defaultName() {
        autoName = "MamoEdit_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        return autoName;
    }

    private void resetName() {
        nameEdited = false;
        nameEdit.setText(defaultName());
    }

    private String chosenName() {
        String n = nameEdit.getText().toString().trim();
        if (!nameEdited || n.isEmpty()) {
            return "MamoEdit_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        }
        n = n.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (n.toLowerCase(Locale.US).endsWith(".mp4")) {
            n = n.substring(0, n.length() - 4);
        }
        n = n.trim();
        return n.isEmpty() ? "MamoEdit" : n;
    }

    /** Dimensione, risoluzione, fps, bitrate, durata di un video (testi gia' formattati). */
    private String[] describe(Uri uri) {
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        try {
            mr.setDataSource(this, uri);
            int w = Integer.parseInt(mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int h = Integer.parseInt(mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            String rr = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            int rot = rr == null ? 0 : Integer.parseInt(rr);
            if (rot == 90 || rot == 270) {
                int t = w;
                w = h;
                h = t;
            }
            long dur = Long.parseLong(mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            String fc = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT);
            String fpsS = "?";
            if (fc != null && dur > 0) {
                fpsS = String.format(Locale.US, "%.1f fps", Long.parseLong(fc) * 1000.0 / dur);
            }
            long size = FileUtil.querySize(this, uri);
            String br = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
            long bitrate = br != null ? Long.parseLong(br) : (size > 0 && dur > 0 ? size * 8000 / dur : 0);
            return new String[]{size > 0 ? FileUtil.humanSize(size) : "?", w + " × " + h, fpsS,
                    String.format(Locale.US, "%.1f Mb/s", bitrate / 1e6), fmt(dur)};
        } catch (Exception e) {
            return new String[]{"?", "?", "?", "?", "?"};
        } finally {
            try {
                mr.release();
            } catch (Exception ignored) {
            }
        }
    }

    private void showInfo(int col, String[] d) {
        for (int r = 0; r < 5; r++) {
            infoCells[r + 1][col].setText(d == null ? "—" : d[r]);
        }
    }

    private void openResult() {
        if (resultUri == null) {
            return;
        }
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(resultUri, "video/mp4");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Nessuna app per aprire il video. Lo trovi in Galleria.",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        autoSave();   // uscita con lo swipe, tasto indietro, home o chiusura dell'app
        if (videoUri != null && videoView.isPlaying()) {
            videoView.pause();
            playBtn.setText("▶");
        }
        soundPause();
        stopSoundTest();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(ticker);
        stopSoundTest();
        releasePrevSound();
        releaseAllClipPrev();
        videoView.release();
        if (compFile != null) {
            //noinspection ResultOfMethodCallIgnored
            compFile.delete();
        }
    }

    // ------------------------------------------------------------------------ utilita'

    private String queryName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) {
                    return n;
                }
            }
        } catch (Exception ignored) {
        }
        String last = uri.getLastPathSegment();
        return last == null ? "file" : last;
    }

    private TextView sectionTitle(String s) {
        TextView t = text(s, 15, R.color.accent, true);
        t.setPadding(0, 0, 0, dp(10));
        return t;
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private TextView text(String s, int sp, int colorRes, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(getColor(colorRes));
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return t;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private abstract static class SimpleSeek implements SeekBar.OnSeekBarChangeListener {
        @Override
        public void onStartTrackingTouch(SeekBar s) {
        }

        @Override
        public void onStopTrackingTouch(SeekBar s) {
        }
    }

    // ------------------------------------------------------------------------ timeline

    /** Striscia di miniature con tagli (rosso), selezione (giallo) e cursore. */
    private static final class Timeline extends View {
        interface SeekListener {
            void onSeek(long ms);
        }

        long dur = 1;
        long pos = 0;
        long selA = -1, selB = -1;
        List<long[]> cuts = new ArrayList<>();
        final List<Bitmap> thumbs = new ArrayList<>();
        SeekListener listener;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect src = new Rect();
        private final Rect dst = new Rect();
        private int token = 0;

        Timeline(Context c) {
            super(c);
            setBackgroundColor(0xFF1A1D24);
        }

        Runnable onPos;

        void setOnSeek(SeekListener l) {
            listener = l;
        }

        void setDuration(long d) {
            dur = Math.max(1, d);
            invalidate();
        }

        void setPos(long p) {
            pos = Math.max(0, Math.min(dur, p));
            invalidate();
            if (onPos != null) {
                onPos.run();
            }
        }

        List<VideoFx.Item> fxMarks = new ArrayList<>();
        int extraRot = 0;
        final java.util.Map<Bitmap, Bitmap> rotCache = new java.util.IdentityHashMap<>();

        void setExtraRot(int deg) {
            extraRot = deg;
            rotCache.clear();
            invalidate();
        }

        private Bitmap rotated(Bitmap b) {
            if (extraRot == 0) {
                return b;
            }
            Bitmap r = rotCache.get(b);
            if (r == null) {
                android.graphics.Matrix m = new android.graphics.Matrix();
                m.postRotate(extraRot);
                r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
                rotCache.put(b, r);
            }
            return r;
        }

        void setFx(List<VideoFx.Item> l) {
            fxMarks = new ArrayList<>(l);
            invalidate();
        }

        List<Long> joins = new ArrayList<>();
        boolean loading = false;

        void setLoading(boolean on) {
            loading = on;
            invalidate();
        }

        void setJoins(List<Long> j) {
            joins = new ArrayList<>(j);
            invalidate();
        }

        interface CutTap {
            void onCutTap(long a, long b);
        }

        CutTap cutTap;
        long selCutA = -1, selCutB = -1;
        private float downX;

        void setOnCutTap(CutTap l) {
            cutTap = l;
        }

        void clearCutSelection() {
            selCutA = selCutB = -1;
            invalidate();
        }

        float cutCenterX() {
            return x((selCutA + selCutB) / 2);
        }

        void setCuts(List<long[]> c) {
            cuts = new ArrayList<>(c);
            if (selCutA >= 0) {
                boolean found = false;
                for (long[] cut : cuts) {
                    if (cut[0] == selCutA && cut[1] == selCutB) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    selCutA = selCutB = -1;
                }
            }
            invalidate();
        }

        void setSelection(long a, long b) {
            selA = a;
            selB = b;
            invalidate();
        }

        void loadThumbs(final Context ctx, final Uri uri) {
            final int my = ++token;
            synchronized (thumbs) {
                thumbs.clear();
            }
            invalidate();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    MediaMetadataRetriever mr = new MediaMetadataRetriever();
                    try {
                        mr.setDataSource(ctx, uri);
                        int n = 10;
                        for (int i = 0; i < n && my == token; i++) {
                            long t = dur * 1000L * i / n;
                            Bitmap b = mr.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                            if (b != null) {
                                int h = 120;
                                int w = Math.max(1, b.getWidth() * h / Math.max(1, b.getHeight()));
                                Bitmap s = Bitmap.createScaledBitmap(b, w, h, true);
                                if (s != b) {
                                    b.recycle();
                                }
                                synchronized (thumbs) {
                                    if (my == token) {
                                        thumbs.add(s);
                                    }
                                }
                            } else {
                                synchronized (thumbs) {
                                    thumbs.add(null);
                                }
                            }
                            postInvalidate();
                        }
                    } catch (Exception ignored) {
                    } finally {
                        try {
                            mr.release();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }).start();
        }

        private float x(long ms) {
            return (float) ms / dur * getWidth();
        }

        private void drawThumbs(Canvas c, int w, int h, int n, Paint p) {
            synchronized (thumbs) {
                for (int i = 0; i < thumbs.size() && i < n; i++) {
                    Bitmap b = thumbs.get(i);
                    if (b == null) {
                        continue;
                    }
                    b = rotated(b);
                    int x0 = w * i / n;
                    int x1 = w * (i + 1) / n;
                    float cellAspect = (x1 - x0) / (float) h;
                    float bAspect = b.getWidth() / (float) b.getHeight();
                    if (bAspect > cellAspect) {
                        int sw = (int) (b.getHeight() * cellAspect);
                        int sx = (b.getWidth() - sw) / 2;
                        src.set(sx, 0, sx + sw, b.getHeight());
                    } else {
                        int sh = (int) (b.getWidth() / cellAspect);
                        int sy = (b.getHeight() - sh) / 2;
                        src.set(0, sy, b.getWidth(), sy + sh);
                    }
                    dst.set(x0, 0, x1, h);
                    c.drawBitmap(b, src, dst, p);
                }
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            int n = 10;
            drawThumbs(c, w, h, n, null);
            float[] u = new float[VideoFx.U_COUNT];
            for (VideoFx.Item f : fxMarks) {
                if (f.isText) {
                    continue;
                }
                long mid = (f.startUs + f.endUs) / 2;
                List<VideoFx.Item> one = new ArrayList<>();
                one.add(f);
                VideoFx.uniforms(one, mid, u);
                c.save();
                c.clipRect(x(f.startUs / 1000), 0, x(f.endUs / 1000), h);
                Paint fp = new Paint(Paint.FILTER_BITMAP_FLAG);
                fp.setColorFilter(new android.graphics.ColorMatrixColorFilter(VideoFx.colorMatrix(u)));
                drawThumbs(c, w, h, n, fp);
                if (VideoFx.needsGrab(u) || u[VideoFx.U_VIG] > 0 || u[VideoFx.U_ZOOM] != 1 || u[VideoFx.U_CRT] > 0
                        || u[VideoFx.U_VHS] > 0) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(0x334DD0E1);
                    c.drawRect(x(f.startUs / 1000), 0, x(f.endUs / 1000), h, paint);
                }
                c.restore();
            }
            // barre degli intervalli: effetti in basso (azzurro), testi sopra (arancio)
            float bh = h * 0.09f;
            paint.setStyle(Paint.Style.FILL);
            for (VideoFx.Item f : fxMarks) {
                paint.setColor(f.isText ? 0xFFFFB74D : 0xFF4DD0E1);
                float y1 = f.isText ? h - bh - 2 : h;
                c.drawRect(x(f.startUs / 1000), y1 - bh, x(f.endUs / 1000), y1, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xAAFF3B30);
            for (long[] cut : cuts) {
                boolean sel = cut[0] == selCutA && cut[1] == selCutB;
                paint.setColor(sel ? 0xDDFF3B30 : 0xAAFF3B30);
                c.drawRect(x(cut[0]), 0, x(cut[1]), h, paint);
                if (sel) {
                    paint.setColor(0xFFFFFFFF);
                    float bw = 3 * getResources().getDisplayMetrics().density;
                    c.drawRect(x(cut[0]), 0, x(cut[1]), bw, paint);
                    c.drawRect(x(cut[0]), h - bw, x(cut[1]), h, paint);
                    c.drawRect(x(cut[0]), 0, x(cut[0]) + bw, h, paint);
                    c.drawRect(x(cut[1]) - bw, 0, x(cut[1]), h, paint);
                }
            }
            paint.setColor(0xAAFF3B30);
            if (selA >= 0 || selB >= 0) {
                long a = selA >= 0 ? selA : selB;
                long b = selB >= 0 ? selB : selA;
                paint.setColor(0x66FFD60A);
                c.drawRect(x(a), 0, x(b), h, paint);
                paint.setColor(0xFFFFD60A);
                c.drawRect(x(a) - 2, 0, x(a) + 2, h, paint);
                c.drawRect(x(b) - 2, 0, x(b) + 2, h, paint);
            }
            paint.setColor(0xFFB388FF);
            for (long jm : joins) {
                float jx = x(jm);
                c.drawRect(jx - 2, 0, jx + 2, h, paint);
            }
            paint.setColor(0xFFFFFFFF);
            float px = x(pos);
            c.drawRect(px - 3, 0, px + 3, h, paint);
            if (loading) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xCC0F1115);
                c.drawRect(0, 0, w, h, paint);
                int n3 = (int) (System.currentTimeMillis() / 400 % 3) + 1;
                String dots = n3 == 1 ? "." : n3 == 2 ? ".." : "...";
                paint.setColor(0xFFECEFF4);
                paint.setTextSize(h * 0.26f);
                paint.setTextAlign(Paint.Align.LEFT);
                paint.setFakeBoldText(true);
                float tw = paint.measureText("Caricamento...");
                c.drawText("Caricamento" + dots, (w - tw) / 2f, h / 2f + h * 0.09f, paint);
                paint.setFakeBoldText(false);
                postInvalidateDelayed(400);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    getParent().requestDisallowInterceptTouchEvent(true);
                    // fallthrough
                case MotionEvent.ACTION_MOVE:
                    long ms = (long) (Math.max(0, Math.min(1, e.getX() / Math.max(1, getWidth())))
                            * dur);
                    setPos(ms);
                    if (listener != null) {
                        listener.onSeek(ms);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    getParent().requestDisallowInterceptTouchEvent(false);
                    if (Math.abs(e.getX() - downX) < 10 * getResources().getDisplayMetrics().density) {
                        // un tocco su una parte rossa la seleziona (compare "Ripristina"), altrove toglie la selezione
                        long tap = (long) (Math.max(0, Math.min(1, e.getX() / Math.max(1, getWidth()))) * dur);
                        long a = -1, b = -1;
                        for (long[] cut : cuts) {
                            if (tap >= cut[0] && tap <= cut[1]) {
                                a = cut[0];
                                b = cut[1];
                                break;
                            }
                        }
                        selCutA = a;
                        selCutB = b;
                        invalidate();
                        if (cutTap != null) {
                            cutTap.onCutTap(a, b);
                        }
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    getParent().requestDisallowInterceptTouchEvent(false);
                    return true;
                default:
                    return super.onTouchEvent(e);
            }
        }
    }
}
