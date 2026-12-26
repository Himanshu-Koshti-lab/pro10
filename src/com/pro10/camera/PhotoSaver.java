package com.pro10.camera;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.ExifInterface;
import android.net.Uri;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Develops each photo in the background and puts it in the Gallery. */
final class PhotoSaver {
    interface Host { void saved(Uri uri, Bitmap thumb, Shot s, String note); void saveFailed(String why); }

    private static final String[] KEEP = {"Make", "Model", "DateTime", "DateTimeOriginal", "DateTimeDigitized", "OffsetTimeOriginal", "SubSecTimeOriginal",
            "ExposureTime", "FNumber", "ISOSpeedRatings", "PhotographicSensitivity", "ExposureBiasValue", "FocalLength", "FocalLengthIn35mmFilm",
            "ApertureValue", "MaxApertureValue", "MeteringMode", "Flash", "WhiteBalance", "ExposureProgram", "DigitalZoomRatio", "LensModel"};

    private final Context ctx;
    private final Host host;
    private final StillRenderer renderer;
    private final ExecutorService one = Executors.newSingleThreadExecutor();

    PhotoSaver(Context c, Host h, StillRenderer r) { ctx = c; host = h; renderer = r; }

    void develop(final byte[] jpeg, final Shot s) {
        one.execute(new Runnable() {
            @Override public void run() {
                try {
                    String note = null;
                    try {
                        filtered(jpeg, s);
                        return;
                    } catch (OutOfMemoryError e) {
                        note = "Saved without the filter: the phone is low on memory.";
                    } catch (Exception e) {
                        note = "Saved without the filter: " + e.getMessage();
                    }
                    plain(jpeg, s, note);        // never lose the picture
                } catch (Throwable e) {
                    host.saveFailed("Photo not saved: " + e.getMessage());
                }
            }
        });
    }

    private void filtered(byte[] jpeg, Shot s) throws Exception {
        File in = new File(ctx.getCacheDir(), "in.jpg"), out = new File(ctx.getCacheDir(), "out.jpg");
        try {
            write(in, jpeg);
            ExifInterface src = new ExifInterface(in.getPath());
            int o = src.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
            int turn = o == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : o == ExifInterface.ORIENTATION_ROTATE_180 ? 180 : o == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
            BitmapFactory.Options op = new BitmapFactory.Options();
            op.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, op);
            int max = Math.min(renderer.maxSize(), 8192);
            op.inSampleSize = 1;
            while (Math.max(op.outWidth, op.outHeight) / op.inSampleSize > max) op.inSampleSize *= 2;
            op.inJustDecodeBounds = false;
            op.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap raw = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, op);
            if (raw == null) throw new IOException("the camera sent an unreadable picture");
            Bitmap done = renderer.render(raw, turn, s);
            FileOutputStream f = new FileOutputStream(out);
            try { done.compress(Bitmap.CompressFormat.JPEG, 96, f); } finally { f.close(); }
            Bitmap small = square(done);
            done.recycle();
            exif(src, out, s);
            Uri u = insert(out, s);
            host.saved(u, small, s, renderer.nobody && !s.spotSet ? "No person found, so the background was not blurred. For things, pick Blur > Object and touch them." : null);
        } finally {
            in.delete();
            out.delete();
        }
    }

    private void plain(byte[] jpeg, Shot s, String note) throws Exception {
        File f = new File(ctx.getCacheDir(), "plain.jpg");
        try {
            write(f, jpeg);
            Uri u = insert(f, s);
            BitmapFactory.Options op = new BitmapFactory.Options();
            op.inSampleSize = 16;
            Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, op);
            host.saved(u, b == null ? null : square(b), s, note);
        } finally {
            f.delete();
        }
    }

    private static Bitmap square(Bitmap b) {
        int n = Math.min(b.getWidth(), b.getHeight());
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(192f / n, 192f / n);
        return Bitmap.createBitmap(b, (b.getWidth() - n) / 2, (b.getHeight() - n) / 2, n, n, m, true);
    }

    private static void exif(ExifInterface from, File to, Shot s) {
        try {
            ExifInterface e = new ExifInterface(to.getPath());
            for (String k : KEEP) {
                String v = from.getAttribute(k);
                if (v != null) e.setAttribute(k, v);
            }
            e.setAttribute(ExifInterface.TAG_ORIENTATION, "1");
            e.setAttribute("Software", "Pro10 Camera");
            e.setAttribute("ImageDescription", s.look.name);
            e.saveAttributes();
        } catch (Exception x) {
            // the photo itself is fine without its data
        }
    }

    private Uri insert(File f, Shot s) throws IOException {
        ContentResolver r = ctx.getContentResolver();
        String name = "Pro10_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date(s.time)) + "_" + s.look.name.replaceAll("[^A-Za-z]", "") + ".jpg";
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        v.put(MediaStore.Images.Media.DATE_TAKEN, s.time);
        v.put("relative_path", "DCIM/Pro10");
        v.put("is_pending", 1);
        Uri u = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        if (u == null) throw new IOException("the Gallery refused the file");
        try {
            OutputStream o = r.openOutputStream(u);
            if (o == null) throw new IOException("no storage");
            InputStream i = new FileInputStream(f);
            try {
                byte[] b = new byte[1 << 16];
                for (int n; (n = i.read(b)) > 0; ) o.write(b, 0, n);
            } finally {
                i.close();
                o.close();
            }
            v.clear();
            v.put("is_pending", 0);
            r.update(u, v, null, null);
        } catch (IOException e) {
            r.delete(u, null, null);
            throw e;
        }
        return u;
    }

    private static void write(File f, byte[] b) throws IOException {
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(b); } finally { o.close(); }
    }
}
