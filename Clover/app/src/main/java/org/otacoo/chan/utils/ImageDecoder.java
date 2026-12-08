/*
 * Clover - 4chan browser https://github.com/Floens/Clover/
 * Copyright (C) 2014  Floens
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.otacoo.chan.utils;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Simple ImageDecoder. Taken from Volley ImageRequest.
 */
public class ImageDecoder {

    private static final ExecutorService DECODE_EXECUTOR = Executors.newFixedThreadPool(2);

    public static void decodeFileOnBackgroundThread(final File file, final int maxWidth, final int maxHeight, ImageDecoderCallback callback) {
        DECODE_EXECUTOR.execute(() -> {
            final Bitmap bitmap = decodeFile(file, maxWidth, maxHeight);

            AndroidUtils.runOnUiThread(() -> {
                callback.onImageBitmap(file, bitmap);
            });
        });
    }

    public interface ImageDecoderCallback {
        void onImageBitmap(File file, Bitmap bitmap);
    }

    public interface ImageSizeCallback {
        void onImageSize(int width, int height);
    }

    public static void decodeImageSizeOnBackgroundThread(final File file, ImageSizeCallback callback) {
        DECODE_EXECUTOR.execute(() -> {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            int width = options.outWidth;
            int height = options.outHeight;

            if (width <= 0 || height <= 0) {
                MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                try {
                    retriever.setDataSource(file.getAbsolutePath());
                    String w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
                    String h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                    if (w != null && h != null) {
                        width = Integer.parseInt(w);
                        height = Integer.parseInt(h);
                    }
                } catch (Exception ignored) {
                } finally {
                    try {
                        retriever.release();
                    } catch (Exception ignored) {
                    }
                }
            }

            final int finalWidth = width;
            final int finalHeight = height;
            AndroidUtils.runOnUiThread(() -> callback.onImageSize(finalWidth, finalHeight));
        });
    }

    public static Bitmap decodeFile(File file, int maxWidth, int maxHeight) {
        if (!file.exists())
            return null;

        try {            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            retriever.setDataSource(file.getAbsolutePath());
            Bitmap frame = retriever.getFrameAtTime();
            retriever.release();
            if (frame != null) {
                int desiredWidth = getResizedDimension(maxWidth, maxHeight, frame.getWidth(), frame.getHeight());
                int desiredHeight = getResizedDimension(maxHeight, maxWidth, frame.getHeight(), frame.getWidth());
                if (frame.getWidth() > desiredWidth || frame.getHeight() > desiredHeight) {
                    Bitmap scaled = Bitmap.createScaledBitmap(frame, desiredWidth, desiredHeight, true);
                    frame.recycle();
                    return scaled;
                }
                return frame;
            }
        } catch (Exception | OutOfMemoryError e) {
            // Not a video or error decoding frame, fallback to regular image decoding
        }

        try {            InputStream fis = new FileInputStream(file);
            return decodeFile(fis, maxWidth, maxHeight);
        } catch (FileNotFoundException e) {
            e.printStackTrace();
            return null;
        }
    }

    public static Bitmap decodeFile(InputStream is, int maxWidth, int maxHeight) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();

        Bitmap bitmap = null;

        try {
            IOUtils.copy(is, baos);
            bitmap = decode(baos.toByteArray(), maxWidth, maxHeight);
        } catch (IOException | OutOfMemoryError e) {
            e.printStackTrace();
        } finally {
            IOUtils.closeQuietly(is);
            IOUtils.closeQuietly(baos);
        }

        return bitmap;
    }

    public static Bitmap decode(byte[] data, int maxWidth, int maxHeight) {
        BitmapFactory.Options decodeOptions = new BitmapFactory.Options();
        Bitmap bitmap;

        // If we have to resize this image, first get the natural bounds.
        decodeOptions.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, decodeOptions);
        int actualWidth = decodeOptions.outWidth;
        int actualHeight = decodeOptions.outHeight;

        // Then compute the dimensions we would ideally like to decode to.
        int desiredWidth = getResizedDimension(maxWidth, maxHeight, actualWidth, actualHeight);
        int desiredHeight = getResizedDimension(maxHeight, maxWidth, actualHeight, actualWidth);

        // Decode to the nearest power of two scaling factor.
        decodeOptions.inJustDecodeBounds = false;

        // decodeOptions.inPreferQualityOverSpeed = PREFER_QUALITY_OVER_SPEED;
        decodeOptions.inSampleSize = findBestSampleSize(actualWidth, actualHeight, desiredWidth, desiredHeight);
        Bitmap tempBitmap = BitmapFactory.decodeByteArray(data, 0, data.length, decodeOptions);

        // If necessary, scale down to the maximal acceptable size.
        if (tempBitmap != null && (tempBitmap.getWidth() > desiredWidth || tempBitmap.getHeight() > desiredHeight)) {
            bitmap = Bitmap.createScaledBitmap(tempBitmap, desiredWidth, desiredHeight, true);
            tempBitmap.recycle();
        } else {
            bitmap = tempBitmap;
        }

        return bitmap;
    }

    private static int getResizedDimension(int maxPrimary, int maxSecondary, int actualPrimary, int actualSecondary) {
        // If no dominant value at all, just return the actual.
        if (maxPrimary == 0 && maxSecondary == 0) {
            return actualPrimary;
        }

        // If primary is unspecified, scale primary to match secondary's scaling ratio.
        if (maxPrimary == 0) {
            double ratio = (double) maxSecondary / (double) actualSecondary;
            return Math.max(1, (int) (actualPrimary * ratio));
        }

        if (maxSecondary == 0) {
            return maxPrimary;
        }

        double ratio = (double) actualSecondary / (double) actualPrimary;
        int resized = maxPrimary;
        if (resized * ratio > maxSecondary) {
            resized = (int) (maxSecondary / ratio);
        }
        return Math.max(1, resized);
    }

    private static int findBestSampleSize(int actualWidth, int actualHeight, int desiredWidth, int desiredHeight) {
        double wr = (double) actualWidth / desiredWidth;
        double hr = (double) actualHeight / desiredHeight;
        double ratio = Math.min(wr, hr);
        float n = 1.0f;
        while ((n * 2) <= ratio) {
            n *= 2;
        }

        return (int) n;
    }
}
