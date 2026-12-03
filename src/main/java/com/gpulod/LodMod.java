package com.gpulod;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LodMod implements ClientModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("gpulod");
    public static final LodStore STORE = new LodStore();
    public static final LodRenderer RENDERER = new LodRenderer();

    private static boolean shader;
    private static Bridge.AdriumView adrium = Bridge.AdriumView.NONE;
    private static int tick;
    private static Object lastLevel;

    @Override
    public void onInitializeClient() {
        try {
            LodConfig.load();
            boolean chunk = Bridge.hook("net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents",
                "CHUNK_LOAD", "Load", a -> STORE.enqueue((Level) a[0], (LevelChunk) a[1]));
            boolean tickOk = Bridge.hook("net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents",
                "END_CLIENT_TICK", "EndTick", a -> onTick());
            boolean render = Bridge.hook("net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents",
                "AFTER_TRANSLUCENT", "AfterTranslucent", a -> renderHook())
                || Bridge.hook("net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents",
                "END", "End", a -> renderHook());
            LOG.info("[gpulod] hook chunk={} tick={} render={} (mixin cadangan tetap aktif) adrium={} iris={} sodium={}",
                chunk, tickOk, render, Bridge.has("adrium"), Bridge.has("iris"), Bridge.has("sodium"));
        } catch (Throwable t) {
            LOG.error("[gpulod] init gagal, mod dinonaktifkan dengan aman: {}", t.toString());
        }
    }

    public static boolean shaderActive() { return shader; }
    public static Bridge.AdriumView adriumView() { return adrium; }

    private static void onTick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (mc.level != lastLevel) { STORE.clear(); lastLevel = mc.level; }
        LodConfig c = LodConfig.get();
        if (!c.enabled) return;
        if (tick++ % 40 == 0) { shader = Bridge.shaderActive(); adrium = Bridge.adrium(); }
        LodRenderer.Eff e = RENDERER.effective(mc, c, shader, adrium);
        STORE.process(e.ingest);
        if (tick % 200 == 0) {
            STORE.evict(c.maxCacheChunks, ((int) Math.floor(mc.player.getX())) >> 4, ((int) Math.floor(mc.player.getZ())) >> 4);
        }
    }

    public static void renderHook() {
        try { RENDERER.render(Minecraft.getInstance(), STORE, shader, adrium); } catch (Throwable ignored) { }
    }
}
