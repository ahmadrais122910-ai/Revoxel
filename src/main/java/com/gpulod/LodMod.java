package com.gpulod;

import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class LodMod implements ClientModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("gpulod");
    public static final LodStore STORE = new LodStore();
    public static final LodRenderer RENDERER = new LodRenderer();
    public static final ServerFetch SERVER = new ServerFetch();

    public static String hookChunk = "-", hookTick = "-", hookRender = "TIDAK ADA";

    private static boolean shader;
    private static Bridge.AdriumView adrium = Bridge.AdriumView.NONE;
    private static int tick;
    private static Object lastLevel;

    // pemindai chunk jauh
    private static int[][] order;
    private static int ptr, ocx, ocz, oR, oIn;
    private static final Set<Long> requested = new HashSet<>();

    @Override
    public void onInitializeClient() {
        try {
            LodConfig.load();
            String base = "net.fabricmc.fabric.api.client.";
            if (Bridge.hook(base + "event.lifecycle.v1.ClientChunkEvents", "CHUNK_LOAD",
                a -> STORE.enqueue((Level) a[0], (LevelChunk) a[1]))) hookChunk = "ok";
            if (Bridge.hook(base + "event.lifecycle.v1.ClientTickEvents", "END_CLIENT_TICK", a -> onTick())) hookTick = "ok";
            String r = Bridge.hookRender(a -> renderHook());
            if (r != null) hookRender = r;
            LOG.info("[gpulod] hook chunk={} tick={} render={} adrium={} iris={} sodium={}",
                hookChunk, hookTick, hookRender, Bridge.has("adrium"), Bridge.has("iris"), Bridge.has("sodium"));
        } catch (Throwable t) {
            LOG.error("[gpulod] init gagal, mod dinonaktifkan dengan aman: {}", t.toString());
        }
    }

    public static boolean shaderActive() { return shader; }
    public static Bridge.AdriumView adriumView() { return adrium; }

    private static void onTick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (mc.level != lastLevel) {
            STORE.clear(); SERVER.reset(); requested.clear(); order = null; lastLevel = mc.level;
        }
        RENDERER.ensureDetected();
        LodConfig c = LodConfig.get();
        if (!c.enabled) return;
        if (tick++ % 40 == 0) { shader = Bridge.shaderActive(); adrium = Bridge.adrium(); }
        LodRenderer.Eff e = RENDERER.effective(mc, c, shader, adrium);
        STORE.drain(SERVER.out, 64);
        STORE.process(e.ingest);
        int pcx = ((int) Math.floor(mc.player.getX())) >> 4, pcz = ((int) Math.floor(mc.player.getZ())) >> 4;
        if (c.serverFetch && SERVER.available(mc)) scan(e, pcx, pcz);
        if (tick % 200 == 0) STORE.evict(c.maxCacheChunks, pcx, pcz);
    }

    private static void scan(LodRenderer.Eff e, int pcx, int pcz) {
        int R = Math.min(e.inner + e.extra, 96), in = Math.max(0, e.inner - 1);
        if (order == null || Math.abs(pcx - ocx) >= 4 || Math.abs(pcz - ocz) >= 4 || R != oR || in != oIn) {
            List<int[]> l = new ArrayList<>();
            for (int dx = -R; dx <= R; dx++)
                for (int dz = -R; dz <= R; dz++) {
                    int d = Math.max(Math.abs(dx), Math.abs(dz));
                    if (d >= in && d <= R) l.add(new int[]{dx, dz});
                }
            l.sort((a, b) -> Integer.compare(a[0] * a[0] + a[1] * a[1], b[0] * b[0] + b[1] * b[1]));
            order = l.toArray(new int[0][]);
            ptr = 0; ocx = pcx; ocz = pcz; oR = R; oIn = in;
            requested.clear();
        }
        int want = Math.max(1, e.ingest / 4), examined = 0;
        List<int[]> pick = new ArrayList<>();
        while (ptr < order.length && pick.size() < want && examined++ < 3000) {
            int[] o = order[ptr++];
            int cx = pcx + o[0], cz = pcz + o[1];
            long k = LodStore.key(cx, cz);
            if (STORE.chunks.containsKey(k) || !requested.add(k)) continue;
            pick.add(new int[]{cx, cz});
        }
        SERVER.request(pick);
    }

    public static void renderHook() {
        try { RENDERER.render(Minecraft.getInstance(), STORE, shader, adrium); } catch (Throwable ignored) { }
    }
}
