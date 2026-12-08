package com.example.douyingetting;

import java.util.ArrayList;

/** Compares aligned luminance regions for cropped or partly covered images. */
final class SimilarImage {
    private static final int SIZE = 48;
    static final int DECODE_SIZE = SIZE * 2;
    private static final int SAMPLE = 8;
    private static final Window FULL = new Window(0, 0, SIZE, SIZE);
    private static final Window[] WINDOWS = windows();
    private static final long QUADRANT = 0x000000000f0f0f0fL;

    private final int[] light;
    private final float aspect;
    private final long[] edges = new long[WINDOWS.length];
    private final long fullEdges;
    private final boolean detailed;

    SimilarImage(int[] pixels, float aspect) {
        this.aspect = aspect;
        int[] raw = new int[SIZE * SIZE];
        int[] tones = new int[16];
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int source = 2 * y * DECODE_SIZE + 2 * x;
                int tone = (luminance(pixels[source]) + luminance(pixels[source + 1])
                        + luminance(pixels[source + DECODE_SIZE]) + luminance(pixels[source + DECODE_SIZE + 1])) / 4;
                raw[y * SIZE + x] = tone;
                tones[tone >> 4]++;
            }
        }
        // Flat graphics with a common outline can correlate even when their colors differ.
        int populatedTones = 0;
        for (int count : tones) if (count >= raw.length / 64) populatedTones++;
        detailed = populatedTones >= 5;
        light = raw.clone();
        for (int y = 1; y < SIZE - 1; y++) {
            for (int x = 1; x < SIZE - 1; x++) {
                int i = y * SIZE + x;
                light[i] = (4 * raw[i] + raw[i - 1] + raw[i + 1] + raw[i - SIZE] + raw[i + SIZE]) / 8;
            }
        }
        fullEdges = edgeHash(FULL);
        if (detailed) {
            for (int i = 0; i < WINDOWS.length; i++) edges[i] = edgeHash(WINDOWS[i]);
        }
    }

    private static int luminance(int color) {
        int alpha = color >>> 24;
        int luma = (3 * ((color >>> 16) & 255) + 6 * ((color >>> 8) & 255) + (color & 255)) / 10;
        return 255 - alpha * (255 - luma) / 255;
    }

    boolean resemblesWhole(SimilarImage other) {
        float ratio = other.aspect / aspect;
        return detailed && other.detailed && ratio >= 0.95f && ratio <= 1.05f
                && matchingQuadrants(FULL, fullEdges, other) == 4;
    }

    boolean resembles(SimilarImage other) {
        if (!detailed || !other.detailed) return false;
        float ratio = other.aspect / aspect;
        if (ratio < 0.45f || ratio > 2.2f) return false;
        return (compatibleRatio(ratio, FULL) && matchingQuadrants(FULL, fullEdges, other) >= 3)
                || contains(other, ratio) || other.contains(this, 1f / ratio);
    }

    private boolean contains(SimilarImage other, float ratio) {
        for (int i = 0; i < WINDOWS.length; i++) {
            Window window = WINDOWS[i];
            if (!compatibleRatio(ratio, window)) continue;
            int matching = matchingQuadrants(window, edges[i], other);
            if (matching >= 3 || (matching == 2 && refinePosition(window, other))) return true;
        }
        return false;
    }

    private static boolean compatibleRatio(float ratio, Window window) {
        return ratio >= window.minRatio && ratio <= window.maxRatio;
    }

    private boolean refinePosition(Window window, SimilarImage other) {
        for (int y = Math.max(0, window.y - 1); y <= Math.min(SIZE - window.height, window.y + 1); y++) {
            for (int x = Math.max(0, window.x - 1); x <= Math.min(SIZE - window.width, window.x + 1); x++) {
                if (x == window.x && y == window.y) continue;
                Window shifted = new Window(x, y, window.width, window.height);
                if (matchingQuadrants(shifted, edgeHash(shifted), other) >= 3) return true;
            }
        }
        return false;
    }

    private int matchingQuadrants(Window window, long hash, SimilarImage other) {
        long difference = hash ^ other.fullEdges;
        int worst = Math.max(Math.max(Long.bitCount(difference & QUADRANT), Long.bitCount(difference & (QUADRANT << 4))),
                Math.max(Long.bitCount(difference & (QUADRANT << 32)), Long.bitCount(difference & (QUADRANT << 36))));
        if (Long.bitCount(difference) - worst > 12) return 0;

        int matching = 0;
        for (int y = 0; y < SAMPLE; y += SAMPLE / 2) {
            for (int x = 0; x < SAMPLE; x += SAMPLE / 2) {
                if (matchesQuadrant(window, other, x, y)) matching++;
            }
        }
        return matching;
    }

    // Correlation allows brightness and contrast changes. Three textured quadrants must agree.
    private boolean matchesQuadrant(Window window, SimilarImage other, int left, int top) {
        int a = 0, b = 0, aa = 0, bb = 0, ab = 0;
        int half = SAMPLE / 2;
        int count = half * half;
        for (int y = top; y < top + half; y++) {
            for (int x = left; x < left + half; x++) {
                int first = sample(window, x, y, SAMPLE, SAMPLE);
                int second = other.sample(FULL, x, y, SAMPLE, SAMPLE);
                a += first;
                b += second;
                aa += first * first;
                bb += second * second;
                ab += first * second;
            }
        }
        int varianceA = count * aa - a * a;
        int varianceB = count * bb - b * b;
        if (Math.min(varianceA, varianceB) < count * count * 12 * 12) return false;
        int covariance = count * ab - a * b;
        return covariance > 0 && (double) covariance * covariance >= 0.87 * 0.87 * varianceA * varianceB;
    }

    private long edgeHash(Window window) {
        long hash = 0;
        for (int y = 0; y < 8; y++) {
            int previous = sample(window, 0, y, 9, 8);
            for (int x = 1; x < 9; x++) {
                int current = sample(window, x, y, 9, 8);
                if (previous > current) hash |= 1L << (y * 8 + x - 1);
                previous = current;
            }
        }
        return hash;
    }

    private int sample(Window window, int column, int row, int columns, int rows) {
        int x = window.x * 256 + (2 * column + 1) * window.width * 128 / columns - 128;
        int y = window.y * 256 + (2 * row + 1) * window.height * 128 / rows - 128;
        int index = (y >> 8) * SIZE + (x >> 8);
        int dx = x & 255, dy = y & 255;
        int top = light[index] * (256 - dx) + light[index + 1] * dx;
        int bottom = light[index + SIZE] * (256 - dx) + light[index + SIZE + 1] * dx;
        return (top * (256 - dy) + bottom * dy) >> 16;
    }

    private static Window[] windows() {
        ArrayList<Window> windows = new ArrayList<>();
        for (int width = SIZE; width >= SIZE / 2; width -= SIZE / 16) {
            for (int height = SIZE; height >= SIZE / 2; height -= SIZE / 16) {
                if (width == SIZE && height == SIZE) continue;
                int stepsX = width == SIZE ? 0 : 4;
                int stepsY = height == SIZE ? 0 : 4;
                for (int x = 0; x <= stepsX; x++) {
                    for (int y = 0; y <= stepsY; y++) {
                        windows.add(new Window(x * (SIZE - width) / 4, y * (SIZE - height) / 4, width, height));
                    }
                }
            }
        }
        return windows.toArray(new Window[0]);
    }

    private static final class Window {
        final int x, y, width, height;
        final float minRatio, maxRatio;

        Window(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            minRatio = 0.84f * width / height;
            maxRatio = 1.19f * width / height;
        }
    }
}
