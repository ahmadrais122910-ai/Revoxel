package com.gpulod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

public class LodConfig {
    public static final int[] DISTANCES = {4, 8, 12, 16, 24, 32, 48, 64, 96, 128, 192, 256};
    public static final int[] CACHES = {2000, 5000, 10000, 20000, 40000};

    public boolean enabled = true;
    /** Jumlah chunk LOD ekstra di luar render distance vanilla (min 4). */
    public int extraChunks = 16;
    /** 0 = detail (4 blok/sel), 1 = 8 blok, 2 = 16 blok. */
    public int tier = 0;
    /** AUTO atau nama GpuProfile. */
    public String profile = "AUTO";
    /** Batas chunk yang diproses per tick (upload budget). */
    public int ingestPerTick = 0; // 0 = ikut profil
    public boolean adriumSync = true;
    public boolean shaderSaver = true;
    /** Singleplayer: muat chunk jauh dari server internal agar LOD langsung terisi. */
    public boolean serverFetch = true;
    public int maxCacheChunks = 10000;

    private static LodConfig inst;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static LodConfig get() {
        if (inst == null) load();
        return inst;
    }

    private static Path path() { return FabricLoader.getInstance().getConfigDir().resolve("gpulod.json"); }

    public static void load() {
        inst = new LodConfig();
        try {
            Path p = path();
            if (Files.exists(p)) {
                try (Reader r = Files.newBufferedReader(p)) {
                    LodConfig c = GSON.fromJson(r, LodConfig.class);
                    if (c != null) inst = c;
                }
            }
        } catch (Throwable t) { LodMod.LOG.warn("[gpulod] config gagal dibaca, pakai default: {}", t.toString()); }
        inst.sanitize();
    }

    public void sanitize() {
        extraChunks = Math.max(4, Math.min(256, extraChunks));
        tier = Math.max(0, Math.min(2, tier));
        ingestPerTick = Math.max(0, Math.min(64, ingestPerTick));
        maxCacheChunks = Math.max(500, Math.min(100000, maxCacheChunks));
        if (profile == null) profile = "AUTO";
    }

    public void save() {
        sanitize();
        try {
            Path p = path();
            Files.createDirectories(p.getParent());
            try (Writer w = Files.newBufferedWriter(p)) { GSON.toJson(this, w); }
        } catch (Throwable t) { LodMod.LOG.warn("[gpulod] config gagal disimpan: {}", t.toString()); }
    }
}
