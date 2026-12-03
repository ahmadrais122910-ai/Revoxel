package com.gpulod;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Layar konfigurasi. Sengaja hanya memakai widget (tanpa override render) supaya
 * tahan terhadap perubahan API gambar antar versi Minecraft.
 */
public class LodScreen extends Screen {
    private static final String[] PROFILES = {"AUTO", "UNIVERSAL", "ADRENO_600", "ADRENO_700", "ADRENO_800"};
    private final Screen parent;

    public LodScreen(Screen parent) {
        super(Component.literal("GPU LOD Lite"));
        this.parent = parent;
    }

    private static Component t(String s) { return Component.literal(s); }

    private Button add(String label, int x, int y, int w, Runnable r, boolean active) {
        Button b = Button.builder(t(label), btn -> { r.run(); if (this.minecraft != null && this.minecraft.screen == this) rebuildWidgets(); }).bounds(x, y, w, 20).build();
        b.active = active;
        addRenderableWidget(b);
        return b;
    }

    private static int step(int[] arr, int cur, int dir) {
        int i = 0;
        for (int j = 0; j < arr.length; j++) if (arr[j] <= cur) i = j;
        return arr[Math.max(0, Math.min(arr.length - 1, i + dir))];
    }

    @Override
    protected void init() {
        LodConfig c = LodConfig.get();
        LodRenderer r = LodMod.RENDERER;
        Bridge.AdriumView ad = LodMod.adriumView();
        int mid = this.width / 2, wL = 150, xL = mid - 155, xR = mid + 5, y;

        String gpu = r.detectedDone ? r.gpuName : "(belum terdeteksi)";
        add("GPU: " + gpu + " | Profil: " + r.detected.label + (r.usable() ? "" : " | DIMATIKAN"), mid - 155, 2, 310, () -> { }, false);
        add("Render: " + LodMod.hookRender + " | panggilan " + r.calls + " | kotak " + r.instanceCount(), mid - 155, 24, 310, () -> { }, false);
        add("Cache " + LodMod.STORE.chunks.size() + " | Server: " + LodMod.SERVER.status + " (" + LodMod.SERVER.fetched + ")"
            + " | Adrium " + (ad.present() ? "ada" : "tidak") + " | Shader " + (LodMod.shaderActive() ? "ya" : "tidak"),
            mid - 155, 46, 310, () -> { }, false);
        if (!r.lastError.isEmpty()) add("Error: " + r.lastError, mid - 155, 68, 310, () -> { }, false);
        y = r.lastError.isEmpty() ? 72 : 92;

        add("LOD: " + (c.enabled ? "ON" : "OFF"), xL, y, wL, () -> c.enabled = !c.enabled, true);
        add("Profil GPU: " + c.profile, xR, y, wL, () -> {
            int i = 0;
            for (int j = 0; j < PROFILES.length; j++) if (PROFILES[j].equalsIgnoreCase(c.profile)) i = j;
            c.profile = PROFILES[(i + 1) % PROFILES.length];
        }, true);
        y += 22;
        add("-", xL, y, 30, () -> c.extraChunks = step(LodConfig.DISTANCES, c.extraChunks, -1), true);
        add("Jarak LOD: +" + c.extraChunks + " chunk", xL + 32, y, wL - 64, () -> { }, false);
        add("+", xL + wL - 30, y, 30, () -> c.extraChunks = step(LodConfig.DISTANCES, c.extraChunks, 1), true);
        add("Detail: " + (c.tier == 0 ? "Tinggi" : c.tier == 1 ? "Sedang" : "Rendah"), xR, y, wL, () -> c.tier = (c.tier + 1) % 3, true);
        y += 22;
        add("-", xL, y, 30, () -> c.ingestPerTick = Math.max(1, (c.ingestPerTick == 0 ? 8 : c.ingestPerTick) - 1), true);
        add("Upload/tick: " + (c.ingestPerTick == 0 ? "auto" : String.valueOf(c.ingestPerTick)), xL + 32, y, wL - 64, () -> c.ingestPerTick = 0, true);
        add("+", xL + wL - 30, y, 30, () -> c.ingestPerTick = Math.min(64, (c.ingestPerTick == 0 ? 8 : c.ingestPerTick) + 1), true);
        add("Sinkron Adrium: " + (c.adriumSync ? "ON" : "OFF"), xR, y, wL, () -> c.adriumSync = !c.adriumSync, true);
        y += 22;
        add("Hemat saat shader: " + (c.shaderSaver ? "ON" : "OFF"), xL, y, wL, () -> c.shaderSaver = !c.shaderSaver, true);
        add("Batas cache: " + c.maxCacheChunks, xR, y, wL, () -> {
            int next = LodConfig.CACHES[0];
            for (int v : LodConfig.CACHES) if (v > c.maxCacheChunks) { next = v; break; }
            c.maxCacheChunks = next;
        }, true);
        y += 22;
        add("Muat dari server: " + (c.serverFetch ? "ON" : "OFF"), xL, y, wL, () -> c.serverFetch = !c.serverFetch, true);
        add("Bersihkan cache LOD", xR, y, wL, LodMod.STORE::clear, true);
        y += 22;
        add("Selesai", mid - 75, y, 150, this::onClose, true);
    }

    @Override
    public void onClose() {
        LodConfig.get().save();
        if (this.minecraft != null) this.minecraft.setScreen(parent);
    }
}
