package com.gpulod;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Profil GPU. Deteksi dari GL_RENDERER/GL_VENDOR. */
public enum GpuProfile {
    UNIVERSAL("Universal", 8, 300_000, 0, 256),
    ADRENO_600("Adreno 600", 4, 120_000, 1, 48),
    ADRENO_700("Adreno 700", 8, 220_000, 0, 96),
    ADRENO_800("Adreno 800", 16, 400_000, 0, 160);

    public final String label;
    public final int defaultIngest, maxInstances, tierFloor, maxExtraChunks;

    GpuProfile(String l, int ing, int inst, int floor, int maxExtra) {
        label = l; defaultIngest = ing; maxInstances = inst; tierFloor = floor; maxExtraChunks = maxExtra;
    }

    private static final Pattern MODEL = Pattern.compile("adreno[^0-9]{0,12}(\\d{3})");

    public static boolean isAdreno(String renderer, String vendor) {
        String r = renderer == null ? "" : renderer.toLowerCase(java.util.Locale.ROOT);
        String v = vendor == null ? "" : vendor.toLowerCase(java.util.Locale.ROOT);
        return r.contains("adreno") || v.contains("qualcomm");
    }

    /** MobileGlues/gl4es/Pojav menyembunyikan nama GPU asli; anggap perangkat mobile Qualcomm kelas menengah. */
    public static boolean isMobileLayer(String renderer) {
        String r = renderer == null ? "" : renderer.toLowerCase(java.util.Locale.ROOT);
        boolean env = false;
        try { env = System.getenv("POJAV_RENDERER") != null; } catch (Throwable ignored) { }
        return env || r.contains("mobileglues") || r.contains("gl4es") || r.contains("zink");
    }

    public static GpuProfile detect(String renderer, String vendor) {
        if (!isAdreno(renderer, vendor)) return isMobileLayer(renderer) ? ADRENO_600 : UNIVERSAL;
        String r = renderer == null ? "" : renderer.toLowerCase(java.util.Locale.ROOT);
        Matcher m = MODEL.matcher(r);
        if (m.find()) {
            int series = Integer.parseInt(m.group(1)) / 100;
            if (series >= 8) return ADRENO_800;
            if (series == 7) return ADRENO_700;
            return ADRENO_600;
        }
        return ADRENO_600; // Qualcomm tanpa angka model: pakai profil paling aman
    }
}
