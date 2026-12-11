package dev.bags156.edgepanel;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Matrix;
import android.graphics.Shader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/** Drawn icons for things that don't come with one: contacts, links, tools, folders and app pairs. */
final class Icons {
    private static final int[] COLORS = {
            Color.rgb(59, 130, 246), Color.rgb(16, 185, 129), Color.rgb(245, 158, 11), Color.rgb(239, 68, 68),
            Color.rgb(139, 92, 246), Color.rgb(236, 72, 153), Color.rgb(20, 184, 166), Color.rgb(100, 116, 139)};

    /** A colored circle with one or two initials. */
    static Drawable letters(Context context, String name, int size) {
        String initials = initials(name);
        int color = COLORS[Math.floorMod(name.hashCode(), COLORS.length)];
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
        paint.setColor(Color.WHITE);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        paint.setTextSize(size * (initials.length() > 1 ? 0.36f : 0.44f));
        paint.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics metrics = paint.getFontMetrics();
        canvas.drawText(initials, size / 2f, size / 2f - (metrics.ascent + metrics.descent) / 2f, paint);
        return new BitmapDrawable(context.getResources(), bitmap);
    }

    /** A dark circle holding a symbol, for quick tools. */
    static Drawable symbol(Context context, String symbol, int size) {
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.rgb(51, 60, 74));
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
        paint.setColor(Color.WHITE);
        paint.setTextSize(size * 0.46f);
        paint.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics metrics = paint.getFontMetrics();
        canvas.drawText(symbol, size / 2f, size / 2f - (metrics.ascent + metrics.descent) / 2f, paint);
        return new BitmapDrawable(context.getResources(), bitmap);
    }

    /** A rounded square showing up to four of a folder's icons. */
    static Drawable folder(Context context, List<Drawable> children, int size) {
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.argb(90, 255, 255, 255));
        float radius = size * 0.24f;
        canvas.drawRoundRect(new RectF(0, 0, size, size), radius, radius, paint);
        int pad = Math.round(size * 0.12f), gap = Math.round(size * 0.06f);
        int cell = (size - pad * 2 - gap) / 2;
        for (int i = 0; i < Math.min(4, children.size()); i++) {
            int left = pad + (i % 2) * (cell + gap), top = pad + (i / 2) * (cell + gap);
            Drawable child = children.get(i).getConstantState() != null
                    ? children.get(i).getConstantState().newDrawable().mutate() : children.get(i);
            child.setBounds(left, top, left + cell, top + cell);
            child.draw(canvas);
        }
        return new BitmapDrawable(context.getResources(), bitmap);
    }

    /** Two app icons overlapping diagonally, for an app pair. */
    static Drawable pair(Context context, Drawable first, Drawable second, int size) {
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        int part = Math.round(size * 0.68f);
        Drawable a = copy(first), b = copy(second);
        a.setBounds(0, 0, part, part);
        a.draw(canvas);
        b.setBounds(size - part, size - part, size, size);
        b.draw(canvas);
        return new BitmapDrawable(context.getResources(), bitmap);
    }

    static Drawable decode(Resources resources, String base64) {
        if (base64 == null) return null;
        try {
            byte[] bytes = Base64.getDecoder().decode(base64);
            Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            return bitmap == null ? null : new BitmapDrawable(resources, bitmap);
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    /** A contact photo, cropped to a circle {@code size} pixels across, or null without one. */
    static Drawable photo(Resources resources, String base64, int size) {
        if (base64 == null || size <= 0) return null;
        try {
            byte[] bytes = Base64.getDecoder().decode(base64);
            Bitmap source = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (source == null) return null;
            Bitmap round = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            BitmapShader shader = new BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            float scale = (float) size / Math.min(source.getWidth(), source.getHeight());
            Matrix fit = new Matrix();
            fit.setScale(scale, scale);
            fit.postTranslate((size - source.getWidth() * scale) / 2f, (size - source.getHeight() * scale) / 2f);
            shader.setLocalMatrix(fit);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            paint.setShader(shader);
            new Canvas(round).drawCircle(size / 2f, size / 2f, size / 2f, paint);
            return new BitmapDrawable(resources, round);
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    /** Shrinks a photo to 160 pixels on its short side and stores it as Base64 JPEG. */
    static String encodePhoto(Bitmap photo) {
        if (photo == null || photo.getWidth() <= 0 || photo.getHeight() <= 0) return null;
        float scale = Math.min(1f, 160f / Math.min(photo.getWidth(), photo.getHeight()));
        Bitmap small = scale < 1f ? Bitmap.createScaledBitmap(photo, Math.max(1, Math.round(photo.getWidth() * scale)),
                Math.max(1, Math.round(photo.getHeight() * scale)), true) : photo;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        small.compress(Bitmap.CompressFormat.JPEG, 85, out);
        String encoded = Base64.getEncoder().encodeToString(out.toByteArray());
        return encoded.length() <= 65536 ? encoded : null;
    }

    /** Scales an icon down and stores it as Base64 PNG, small enough to keep in settings and backups. */
    static String encode(Drawable drawable) {
        if (drawable == null) return null;
        Bitmap bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Drawable copy = copy(drawable);
        copy.setBounds(0, 0, 128, 128);
        copy.draw(canvas);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        String encoded = Base64.getEncoder().encodeToString(out.toByteArray());
        return encoded.length() <= 65536 ? encoded : null;
    }

    static String initials(String name) {
        String[] words = name.trim().split("\\s+");
        StringBuilder result = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) continue;
            result.appendCodePoint(word.codePointAt(0));
            if (result.length() >= 2 || words.length == 1) break;
        }
        return result.length() == 0 ? "?" : result.toString().toUpperCase(Locale.getDefault());
    }

    private static Drawable copy(Drawable drawable) {
        Drawable.ConstantState state = drawable.getConstantState();
        return state != null ? state.newDrawable().mutate() : drawable;
    }

    private Icons() {}
}
