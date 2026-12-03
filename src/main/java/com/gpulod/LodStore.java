package com.gpulod;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Cache LOD: tiap chunk = 4x4 sel (warna + tinggi). Hanya dipakai dari thread klien. */
public final class LodStore {
    public final Map<Long, int[]> chunks = new HashMap<>();
    private final ArrayDeque<Object[]> queue = new ArrayDeque<>();
    public int version = 0;

    public static long key(int cx, int cz) { return ((long) cx << 32) | (cz & 0xffffffffL); }
    public static int kx(long k) { return (int) (k >> 32); }
    public static int kz(long k) { return (int) k; }

    public void enqueue(Level level, LevelChunk chunk) {
        if (queue.size() > 1024) queue.pollFirst();
        queue.addLast(new Object[]{level, chunk});
    }

    public void process(int budget) {
        for (int i = 0; i < budget; i++) {
            Object[] e = queue.pollFirst();
            if (e == null) break;
            try { ingest((Level) e[0], (LevelChunk) e[1]); } catch (Throwable ignored) { }
        }
    }

    private void ingest(Level level, LevelChunk ch) {
        Object[] r = sample(level, ch);
        chunks.put((Long) r[0], (int[]) r[1]);
        version++;
    }

    /** Aman dipanggil dari thread server maupun klien. Hasil: {key, int[32]}. */
    public static Object[] sample(Level level, ChunkAccess ch) {
        int minX = ch.getPos().getMinBlockX(), minZ = ch.getPos().getMinBlockZ();
        int[] d = new int[32];
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        for (int cz = 0; cz < 4; cz++) {
            for (int cx = 0; cx < 4; cx++) {
                int lx = cx * 4 + 2, lz = cz * 4 + 2;
                int top = ch.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz) - 1;
                mp.set(minX + lx, top, minZ + lz);
                int col = 0x7f7f7f;
                try {
                    BlockState bs = ch.getBlockState(mp);
                    int c = bs.getMapColor(level, mp).col;
                    col = c != 0 ? c : 0x3b6a9a;
                } catch (Throwable ignored) { }
                int idx = cz * 4 + cx;
                d[idx] = col;
                d[16 + idx] = top;
            }
        }
        return new Object[]{key(minX >> 4, minZ >> 4), d};
    }

    public void drain(java.util.Queue<Object[]> in, int max) {
        for (int i = 0; i < max; i++) {
            Object[] r = in.poll();
            if (r == null) break;
            chunks.put((Long) r[0], (int[]) r[1]);
            version++;
        }
    }

    public void clear() { chunks.clear(); queue.clear(); version++; }

    /** Buang chunk terjauh jika melebihi kapasitas. */
    public void evict(int max, int pcx, int pcz) {
        if (chunks.size() <= max) return;
        List<Long> keys = new ArrayList<>(chunks.keySet());
        keys.sort((a, b) -> Integer.compare(dist(b, pcx, pcz), dist(a, pcx, pcz)));
        int remove = chunks.size() - max + max / 10;
        for (int i = 0; i < remove && i < keys.size(); i++) chunks.remove(keys.get(i));
        version++;
    }

    private static int dist(long k, int pcx, int pcz) {
        return Math.max(Math.abs(kx(k) - pcx), Math.abs(kz(k) - pcz));
    }
}
