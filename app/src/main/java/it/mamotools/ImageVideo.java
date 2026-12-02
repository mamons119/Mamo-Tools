package it.mamotools;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.media.ExifInterface;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.view.Surface;

import java.io.File;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Trasforma una foto in un breve video muto (H.264): cosi' un'immagine nel Video Editor e' una clip
 * vera, con effetti, zoom, transizioni e tagli come tutte le altre. Il file dura {@link #MAX_SEC}
 * secondi; la durata scelta dall'utente e' solo la parte usata.
 */
final class ImageVideo {
    static final int MAX_SEC = 60;
    private static final int FPS = 10;
    private static final long FRAME_US = 1000000L / FPS;

    private ImageVideo() {
    }

    /** Dimensioni pari entro il lato massimo dato, con lo stesso rapporto di (w,h). */
    static int[] fit(int w, int h, int maxSide) {
        if (w <= 0 || h <= 0) {
            return new int[]{1280, 720};
        }
        float k = Math.min(1f, maxSide / (float) Math.max(w, h));
        int ow = Math.max(2, Math.round(w * k) & ~1);
        int oh = Math.max(2, Math.round(h * k) & ~1);
        return new int[]{ow, oh};
    }

    /** Dimensioni (con rotazione EXIF applicata) dell'immagine, senza caricarla tutta. */
    static int[] imageSize(Context c, Uri uri) {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(in, null, o);
            int rot = exifRotation(c, uri);
            if (rot == 90 || rot == 270) {
                return new int[]{o.outHeight, o.outWidth};
            }
            return new int[]{o.outWidth, o.outHeight};
        } catch (Exception e) {
            return new int[]{0, 0};
        }
    }

    private static int exifRotation(Context c, Uri uri) {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            ExifInterface ex = new ExifInterface(in);
            int o = ex.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (o == ExifInterface.ORIENTATION_ROTATE_90) {
                return 90;
            }
            if (o == ExifInterface.ORIENTATION_ROTATE_180) {
                return 180;
            }
            if (o == ExifInterface.ORIENTATION_ROTATE_270) {
                return 270;
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    /** Carica l'immagine e la mette al centro di una tela w x h su fondo nero (senza deformarla). */
    private static Bitmap canvasBitmap(Context c, Uri uri, int w, int h) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, o);
        }
        int sample = 1;
        while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) {
            sample *= 2;
        }
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        Bitmap src;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            src = BitmapFactory.decodeStream(in, null, o2);
        }
        if (src == null) {
            throw new IllegalStateException("immagine non leggibile");
        }
        int rot = exifRotation(c, uri);
        if (rot != 0) {
            Matrix m = new Matrix();
            m.postRotate(rot);
            Bitmap r = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
            if (r != src) {
                src.recycle();
            }
            src = r;
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        cv.drawColor(Color.BLACK);
        float k = Math.min(w / (float) src.getWidth(), h / (float) src.getHeight());
        int dw = Math.max(1, Math.round(src.getWidth() * k));
        int dh = Math.max(1, Math.round(src.getHeight() * k));
        int l = (w - dw) / 2, t = (h - dh) / 2;
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
        cv.drawBitmap(src, null, new Rect(l, t, l + dw, t + dh), p);
        src.recycle();
        return out;
    }

    /** Crea (o riusa) il video dell'immagine. Va chiamato fuori dal thread principale. */
    static File make(Context c, Uri img, int w, int h) throws Exception {
        File dir = new File(c.getFilesDir(), "imgclips");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        String key = Integer.toHexString((img.toString() + "|" + w + "x" + h).hashCode());
        File out = new File(dir, "img_" + key + "_" + w + "x" + h + ".mp4");
        if (out.exists() && out.length() > 0) {
            return out;
        }
        File tmp = new File(dir, out.getName() + ".tmp");
        Bitmap bmp = canvasBitmap(c, img, w, h);
        try {
            encode(bmp, w, h, tmp);
        } finally {
            bmp.recycle();
        }
        if (!tmp.renameTo(out)) {
            throw new IllegalStateException("file non scrivibile");
        }
        return out;
    }

    private static final String VS = "attribute vec4 aPos;attribute vec2 aTex;varying vec2 vTex;"
            + "void main(){gl_Position=aPos;vTex=aTex;}";
    private static final String FS = "precision mediump float;varying vec2 vTex;uniform sampler2D sTex;"
            + "void main(){gl_FragColor=texture2D(sTex,vTex);}";

    private static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        return s;
    }

    private static void encode(Bitmap bmp, int w, int h, File out) throws Exception {
        MediaFormat fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
        fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        fmt.setInteger(MediaFormat.KEY_BIT_RATE, Math.max(800000, Math.min(6000000, w * h * 2)));
        fmt.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        MediaCodec enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        MediaMuxer mux = null;
        EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
        EGLContext ctx = EGL14.EGL_NO_CONTEXT;
        EGLSurface esf = EGL14.EGL_NO_SURFACE;
        Surface in = null;
        boolean muxStarted = false;
        try {
            enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            in = enc.createInputSurface();
            enc.start();
            mux = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);

            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] ver = new int[2];
            EGL14.eglInitialize(dpy, ver, 0, ver, 1);
            int[] cfgAttr = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142, 1, EGL14.EGL_NONE};
            EGLConfig[] cfg = new EGLConfig[1];
            int[] n = new int[1];
            EGL14.eglChooseConfig(dpy, cfgAttr, 0, cfg, 0, 1, n, 0);
            if (n[0] < 1) {
                throw new IllegalStateException("EGL non disponibile");
            }
            ctx = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT,
                    new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            esf = EGL14.eglCreateWindowSurface(dpy, cfg[0], in, new int[]{EGL14.EGL_NONE}, 0);
            EGL14.eglMakeCurrent(dpy, esf, esf, ctx);

            int prog = GLES20.glCreateProgram();
            GLES20.glAttachShader(prog, shader(GLES20.GL_VERTEX_SHADER, VS));
            GLES20.glAttachShader(prog, shader(GLES20.GL_FRAGMENT_SHADER, FS));
            GLES20.glLinkProgram(prog);
            GLES20.glUseProgram(prog);
            int aPos = GLES20.glGetAttribLocation(prog, "aPos");
            int aTex = GLES20.glGetAttribLocation(prog, "aTex");
            float[] quad = {-1, -1, 0, 1, 1, -1, 1, 1, -1, 1, 0, 0, 1, 1, 1, 0};
            FloatBuffer fb = ByteBuffer.allocateDirect(quad.length * 4).order(ByteOrder.nativeOrder())
                    .asFloatBuffer();
            fb.put(quad);
            fb.position(0);
            fb.position(0);
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, fb);
            GLES20.glEnableVertexAttribArray(aPos);
            fb.position(2);
            GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, fb);
            GLES20.glEnableVertexAttribArray(aTex);
            int[] tex = new int[1];
            GLES20.glGenTextures(1, tex, 0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
            GLES20.glViewport(0, 0, w, h);

            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            int track = -1;
            int total = MAX_SEC * FPS;
            for (int i = 0; i <= total; i++) {
                boolean last = i == total;
                if (!last) {
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                    EGLExt.eglPresentationTimeANDROID(dpy, esf, i * FRAME_US * 1000L);
                    EGL14.eglSwapBuffers(dpy, esf);
                } else {
                    enc.signalEndOfInputStream();
                }
                while (true) {
                    int ix = enc.dequeueOutputBuffer(bi, last ? 10000 : 0);
                    if (ix == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!last) {
                            break;
                        }
                        continue;
                    } else if (ix == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = mux.addTrack(enc.getOutputFormat());
                        mux.start();
                        muxStarted = true;
                    } else if (ix >= 0) {
                        ByteBuffer ob = enc.getOutputBuffer(ix);
                        if ((bi.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            bi.size = 0;
                        }
                        if (bi.size > 0 && muxStarted && ob != null) {
                            ob.position(bi.offset);
                            ob.limit(bi.offset + bi.size);
                            mux.writeSampleData(track, ob, bi);
                        }
                        boolean eos = (bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        enc.releaseOutputBuffer(ix, false);
                        if (eos) {
                            return;
                        }
                    }
                }
            }
        } finally {
            try {
                enc.stop();
            } catch (Exception ignored) {
            }
            enc.release();
            if (mux != null) {
                try {
                    if (muxStarted) {
                        mux.stop();
                    }
                } catch (Exception ignored) {
                }
                mux.release();
            }
            if (dpy != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (esf != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(dpy, esf);
                }
                if (ctx != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(dpy, ctx);
                }
                EGL14.eglTerminate(dpy);
            }
            if (in != null) {
                in.release();
            }
        }
    }
}
