package com.july.os.media;

import android.content.ContentUris;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Album covers for local music: the media database's album art, else the picture embedded in the
 * file. Decoded small (≤ 2x the largest place it's shown) and cached; loads off the UI thread.
 */
public final class Art {

    public interface Callback {
        void onArt();
    }

    private static final Uri ALBUM_ART = Uri.parse("content://media/external/audio/albumart");
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final Set<String> loading = new HashSet<String>();
    private final Set<String> missing = new HashSet<String>();
    private volatile boolean noMediaDb; // this ROM has no media provider: don't ask for each cover
    // An eighth of the heap (at least 4 MB): enough for a screen of covers plus Cover Flow's shelf,
    // so what's on screen never pushes itself out and gets decoded again in a loop.
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(
            (int) Math.max(4L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 8)) {
        @Override
        protected int sizeOf(String k, Bitmap b) {
            return b.getRowBytes() * b.getHeight();
        }
    };

    public Art(Context ctx) {
        app = ctx.getApplicationContext();
    }

    /** Cover for a track at roughly {@code px} pixels, or null while it loads / when there is none. */
    public Bitmap get(final Track t, final int px, final Callback cb) {
        if (t == null) return null;
        final int target = px <= 60 ? 96 : px <= 180 ? 200 : 300;
        final String key = t.albumId + ":" + target;
        Bitmap b = cache.get(key);
        if (b != null) return b;
        synchronized (loading) {
            if (loading.contains(key) || missing.contains(key)) return null;
            loading.add(key);
        }
        pool.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap out = decode(t, target);
                synchronized (loading) {
                    loading.remove(key);
                    if (out == null) missing.add(key);
                }
                if (out != null) {
                    cache.put(key, out);
                    if (cb != null) main.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.onArt();
                        }
                    });
                }
            }
        });
        return null;
    }

    /** cover.jpg / folder.jpg next to the song. */
    private static byte[] folderArt(java.io.File dir) {
        if (dir == null) return null;
        String[] names = {"cover.jpg", "folder.jpg", "cover.png", "folder.png", "front.jpg", "album.jpg"};
        java.io.File[] kids = dir.listFiles();
        if (kids == null) return null;
        for (String n : names) {
            for (java.io.File k : kids) {
                if (!k.getName().equalsIgnoreCase(n) || k.length() > 4 * 1024 * 1024) continue;
                java.io.FileInputStream in = null;
                try {
                    in = new java.io.FileInputStream(k);
                    byte[] b = new byte[(int) k.length()];
                    int off = 0, r;
                    while (off < b.length && (r = in.read(b, off, b.length - off)) > 0) off += r;
                    return b;
                } catch (Exception ignored) {
                } finally {
                    if (in != null) try { in.close(); } catch (Exception ignored) { }
                }
            }
        }
        return null;
    }

    private Bitmap decode(Track t, int target) {
        byte[] bytes = null;
        InputStream in = null;
        if (!noMediaDb) {
            android.content.ContentProviderClient pc = app.getContentResolver().acquireContentProviderClient(ALBUM_ART);
            if (pc == null) noMediaDb = true;
            else pc.release();
        }
        if (!noMediaDb) try {
            in = app.getContentResolver().openInputStream(ContentUris.withAppendedId(ALBUM_ART, t.albumId));
            if (in != null) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                bytes = bo.toByteArray();
            }
        } catch (Exception ignored) {
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) { }
        }
        if (bytes == null && t.path != null) {
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(t.path);
                bytes = r.getEmbeddedPicture();
            } catch (Exception ignored) {
            } finally {
                try { r.release(); } catch (Exception ignored) { }
            }
        }
        if (bytes == null && t.path != null) bytes = folderArt(new java.io.File(t.path).getParentFile());
        if (bytes == null) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
        int s = 1;
        while (o.outWidth / (s * 2) >= target && o.outHeight / (s * 2) >= target) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap b = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
        // Sampling only halves, so a 1000px cover lands at 500px: scale to the size it's shown at.
        if (b != null && Math.max(b.getWidth(), b.getHeight()) > target * 5 / 4) {
            float k = (float) target / Math.max(b.getWidth(), b.getHeight());
            Bitmap sc = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)), Math.max(1, Math.round(b.getHeight() * k)), true);
            if (sc != b) b.recycle();
            b = sc;
        }
        return b;
    }
}
