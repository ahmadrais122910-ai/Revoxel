package com.gpulod;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Singleplayer: minta server internal memuat chunk di luar render distance, lalu sampel
 * warna/tinggi di thread server. Semua lewat refleksi supaya aman terhadap perubahan API.
 */
public final class ServerFetch {
    public final Queue<Object[]> out = new ConcurrentLinkedQueue<>();
    private final AtomicInteger pending = new AtomicInteger();
    public String status = "belum dicoba";
    public int fetched;

    private Method execute, getChunk;
    private Object src, full;
    private Level serverLevel;
    private Object server;
    private Object boundLevel;

    public void reset() { out.clear(); boundLevel = null; src = null; pending.set(0); }

    public boolean available(Minecraft mc) {
        try {
            if (mc.level == null) return false;
            if (boundLevel == mc.level && src != null) return true;
            Object srv = Minecraft.class.getMethod("getSingleplayerServer").invoke(mc);
            if (srv == null) { status = "multiplayer (hanya cache lokal)"; return false; }
            Method getLevel = null;
            for (Method m : srv.getClass().getMethods())
                if (m.getName().equals("getLevel") && m.getParameterCount() == 1) { getLevel = m; break; }
            if (getLevel == null) { status = "getLevel tidak ada"; return false; }
            Object lvl = getLevel.invoke(srv, mc.level.dimension());
            if (lvl == null) { status = "level server null"; return false; }
            Object cs = lvl.getClass().getMethod("getChunkSource").invoke(lvl);
            Method gc = null;
            for (Method m : cs.getClass().getMethods())
                if (m.getName().equals("getChunk") && m.getParameterCount() == 4) { gc = m; break; }
            if (gc == null) { status = "getChunk(4) tidak ada"; return false; }
            Class<?> cst = null;
            for (String n : new String[]{"net.minecraft.world.level.chunk.status.ChunkStatus", "net.minecraft.world.level.chunk.ChunkStatus"}) {
                try { cst = Class.forName(n); break; } catch (Throwable ignored) { }
            }
            if (cst == null) { status = "ChunkStatus tidak ada"; return false; }
            full = cst.getField("FULL").get(null);
            execute = srv.getClass().getMethod("execute", Runnable.class);
            server = srv; src = cs; getChunk = gc; serverLevel = (Level) lvl; boundLevel = mc.level;
            status = "aktif (server internal)";
            return true;
        } catch (Throwable t) {
            status = "gagal: " + t.getClass().getSimpleName();
            return false;
        }
    }

    public void request(List<int[]> coords) {
        if (src == null || pending.get() >= 3 || coords.isEmpty()) return;
        pending.incrementAndGet();
        final Object s = src, f = full; final Method gc = getChunk; final Level lv = serverLevel;
        try {
            execute.invoke(server, (Runnable) () -> {
                try {
                    for (int[] c : coords) {
                        try {
                            Object ca = gc.invoke(s, c[0], c[1], f, true);
                            if (ca instanceof ChunkAccess chunk) { out.add(LodStore.sample(lv, chunk)); fetched++; }
                        } catch (Throwable ignored) { }
                    }
                } finally { pending.decrementAndGet(); }
            });
        } catch (Throwable t) { pending.decrementAndGet(); status = "execute gagal"; }
    }
}
