package com.gpulod;

import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL33;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import java.util.Map;

/**
 * Renderer LOD GPU: satu draw call instanced (30 vertex per kotak, dibangkitkan di vertex shader
 * dari gl_VertexID sehingga tanpa VBO geometri). State GL disimpan & dipulihkan tiap frame.
 */
public final class LodRenderer {
    private static final int FLOATS = 8;

    private int program, vao, vbo, uV, uP, uCam, uFogS, uFogE, uFogC;
    private boolean ready, dead, es;
    private int fails;
    private FloatBuffer buf;
    private int count;
    private int lastVersion = -1, lastCx = Integer.MIN_VALUE, lastCz = Integer.MIN_VALUE, lastKey = -1, rebuildCooldown;
    private long lastFrame;

    public GpuProfile detected = GpuProfile.UNIVERSAL;
    public String gpuName = "?";
    public boolean usable() { return !dead; }
    public int instanceCount() { return count; }
    public long calls;
    public boolean detectedDone;
    public String lastError = "";

    private static final String VS = """
        layout(location=0) in vec4 iA;
        layout(location=1) in vec4 iB;
        uniform mat4 uV; uniform mat4 uP; uniform vec3 uCam;
        out vec3 vCol; out float vDist;
        void main() {
            int f = gl_VertexID / 6; int k = gl_VertexID % 6;
            int q = (k == 0) ? 0 : (k == 1) ? 1 : (k == 2) ? 2 : (k == 3) ? 2 : (k == 4) ? 1 : 3;
            float u = float(q & 1); float v = float(q >> 1);
            vec3 o; vec3 a; vec3 b; float sh;
            if (f == 0)      { o = vec3(0,1,0); a = vec3(1,0,0); b = vec3(0,0,1); sh = 1.0; }
            else if (f == 1) { o = vec3(1,0,0); a = vec3(0,0,1); b = vec3(0,1,0); sh = 0.65; }
            else if (f == 2) { o = vec3(0,0,0); a = vec3(0,0,1); b = vec3(0,1,0); sh = 0.65; }
            else if (f == 3) { o = vec3(0,0,1); a = vec3(1,0,0); b = vec3(0,1,0); sh = 0.8; }
            else             { o = vec3(0,0,0); a = vec3(1,0,0); b = vec3(0,1,0); sh = 0.8; }
            vec3 l = o + a * u + b * v;
            vec3 w = vec3(iA.x, iA.y, iA.z) + l * vec3(iA.w, iB.x, iA.w);
            vec3 rel = w - uCam;
            vCol = iB.yzw * sh;
            vDist = length(rel.xz);
            gl_Position = uP * uV * vec4(rel, 1.0);
        }
        """;
    private static final String FS = """
        in vec3 vCol; in float vDist;
        uniform float uFogS; uniform float uFogE; uniform vec3 uFogC;
        out vec4 fragColor;
        void main() {
            float t = clamp((vDist - uFogS) / max(uFogE - uFogS, 1.0), 0.0, 1.0);
            fragColor = vec4(mix(vCol, uFogC, t * t), 1.0);
        }
        """;

    /** Deteksi GPU dari thread utama (konteks GL aktif) tanpa menunggu frame render pertama. */
    public void ensureDetected() {
        if (detectedDone) return;
        try {
            String r = GL11.glGetString(GL11.GL_RENDERER), ve = GL11.glGetString(GL11.GL_VENDOR);
            if (r == null) return;
            gpuName = r;
            detected = GpuProfile.detect(r, ve);
            detectedDone = true;
            LodMod.LOG.info("[gpulod] deteksi awal: renderer='{}' vendor='{}' -> {}", r, ve, detected.label);
        } catch (Throwable ignored) { }
    }

    private int compile(int type, String src) {
        int s = GL20.glCreateShader(type);
        GL20.glShaderSource(s, src);
        GL20.glCompileShader(s);
        if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == 0)
            throw new IllegalStateException(GL20.glGetShaderInfoLog(s));
        return s;
    }

    private void init() {
        String r = GL11.glGetString(GL11.GL_RENDERER), ve = GL11.glGetString(GL11.GL_VENDOR), gv = GL11.glGetString(GL11.GL_VERSION);
        gpuName = r == null ? "?" : r;
        detected = GpuProfile.detect(r, ve);
        es = gv != null && gv.contains("OpenGL ES");
        LodMod.LOG.info("[gpulod] GPU='{}' vendor='{}' version='{}' -> profil {}", r, ve, gv, detected.label);
        String head = es ? "#version 300 es\nprecision highp float;\nprecision highp int;\n" : "#version 330 core\n";
        int vs = compile(GL20.GL_VERTEX_SHADER, head + VS), fs = compile(GL20.GL_FRAGMENT_SHADER, head + FS);
        program = GL20.glCreateProgram();
        GL20.glAttachShader(program, vs); GL20.glAttachShader(program, fs);
        GL20.glLinkProgram(program);
        if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == 0)
            throw new IllegalStateException(GL20.glGetProgramInfoLog(program));
        GL20.glDeleteShader(vs); GL20.glDeleteShader(fs);
        uV = GL20.glGetUniformLocation(program, "uV"); uP = GL20.glGetUniformLocation(program, "uP");
        uCam = GL20.glGetUniformLocation(program, "uCam");
        uFogS = GL20.glGetUniformLocation(program, "uFogS"); uFogE = GL20.glGetUniformLocation(program, "uFogE");
        uFogC = GL20.glGetUniformLocation(program, "uFogC");
        int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING), prevVbo = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        vao = GL30.glGenVertexArrays();
        vbo = GL15.glGenBuffers();
        GL30.glBindVertexArray(vao);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
        GL20.glEnableVertexAttribArray(0); GL20.glVertexAttribPointer(0, 4, GL11.GL_FLOAT, false, FLOATS * 4, 0L);
        GL20.glEnableVertexAttribArray(1); GL20.glVertexAttribPointer(1, 4, GL11.GL_FLOAT, false, FLOATS * 4, 16L);
        GL33.glVertexAttribDivisor(0, 1); GL33.glVertexAttribDivisor(1, 1);
        GL30.glBindVertexArray(prevVao); GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, prevVbo);
        ready = true;
        detectedDone = true;
    }

    /** Parameter efektif (setelah profil, Adrium, shader). */
    public static final class Eff { public int inner, extra, tier, ingest, maxInst; public GpuProfile prof; }

    public Eff effective(Minecraft mc, LodConfig c, boolean shader, Bridge.AdriumView ad) {
        Eff e = new Eff();
        GpuProfile p = detected;
        if (!"AUTO".equalsIgnoreCase(c.profile)) {
            try { p = GpuProfile.valueOf(c.profile.toUpperCase(java.util.Locale.ROOT)); } catch (Throwable ignored) { }
        }
        e.prof = p;
        int rd = mc.options.renderDistance().get();
        boolean sync = c.adriumSync && ad.present() && ad.enabled();
        e.inner = (sync && shader && ad.scaleUnderShader() && ad.shaderMaxChunks() > 0) ? Math.min(rd, ad.shaderMaxChunks()) : rd;
        e.extra = Math.min(c.extraChunks, p.maxExtraChunks);
        e.tier = Math.max(c.tier, p.tierFloor);
        if (shader && c.shaderSaver) { e.tier = Math.min(2, e.tier + 1); e.extra = Math.max(4, e.extra * 3 / 4); }
        e.ingest = c.ingestPerTick > 0 ? c.ingestPerTick : p.defaultIngest;
        e.maxInst = p.maxInstances;
        return e;
    }

    private void rebuild(LodStore store, Eff e, int pcx, int pcz) {
        int cap = e.maxInst;
        if (buf == null || buf.capacity() < cap * FLOATS) {
            if (buf != null) MemoryUtil.memFree(buf);
            buf = MemoryUtil.memAllocFloat(cap * FLOATS);
        }
        buf.clear();
        int n = 0;
        int outer = e.inner + e.extra;
        for (Map.Entry<Long, int[]> en : store.chunks.entrySet()) {
            long k = en.getKey();
            int dx = LodStore.kx(k) - pcx, dz = LodStore.kz(k) - pcz;
            int d = Math.max(Math.abs(dx), Math.abs(dz));
            if (d < e.inner || d > outer) continue;
            int t = e.tier + (d > e.inner + e.extra / 2 ? 1 : 0);
            t = Math.min(t, 2);
            int step = 1 << t;          // sel per sisi gabungan (1,2,4)
            int cells = 4 / step;        // jumlah kotak per sumbu
            float size = 4f * step;
            int[] data = en.getValue();
            for (int cz = 0; cz < cells; cz++) {
                for (int cx = 0; cx < cells; cx++) {
                    if (n >= cap) break;
                    int idx = (cz * step) * 4 + (cx * step);
                    int col = data[idx];
                    float top = data[16 + idx] + 1f;
                    float y0 = Math.max(top - 32f, -64f);
                    buf.put(LodStore.kx(k) * 16f + cx * size).put(y0).put(LodStore.kz(k) * 16f + cz * size).put(size);
                    buf.put(top - y0).put(((col >> 16) & 255) / 255f).put(((col >> 8) & 255) / 255f).put((col & 255) / 255f);
                    n++;
                }
            }
        }
        buf.flip();
        count = n;
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, buf, GL15.GL_STREAM_DRAW);
    }

    public void render(Minecraft mc, LodStore store, boolean shader, Bridge.AdriumView ad) {
        if (dead || mc.level == null || mc.player == null) return;
        LodConfig c = LodConfig.get();
        if (!c.enabled) return;
        calls++;
        long now = System.nanoTime();
        if (now - lastFrame < 1_000_000L) return; // dua hook di frame yang sama
        lastFrame = now;
        int prog = 0, vaoB = 0, arr = 0, depthFunc = 0; boolean depth = false, cull = false, blend = false, mask = true;
        boolean saved = false;
        try {
            if (!ready) init();
            prog = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            vaoB = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
            arr = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
            depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            blend = GL11.glIsEnabled(GL11.GL_BLEND);
            mask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
            saved = true;

            Eff e = effective(mc, c, shader, ad);
            double px = mc.player.getX(), py = mc.player.getEyeY(), pz = mc.player.getZ();
            int pcx = (int) Math.floor(px) >> 4, pcz = (int) Math.floor(pz) >> 4;
            int key = e.inner * 1000 + e.extra * 10 + e.tier + (c.enabled ? 100000 : 0);
            boolean moved = pcx != lastCx || pcz != lastCz;
            if (rebuildCooldown > 0) rebuildCooldown--;
            if (moved || key != lastKey || (store.version != lastVersion && rebuildCooldown == 0)) {
                rebuild(store, e, pcx, pcz);
                lastCx = pcx; lastCz = pcz; lastKey = key; lastVersion = store.version; rebuildCooldown = 20;
            }
            if (count > 0) {
                float yaw = (float) Math.toRadians(mc.player.getYRot()), pitch = (float) Math.toRadians(mc.player.getXRot());
                float fx = (float) (-Math.sin(yaw) * Math.cos(pitch)), fy = (float) -Math.sin(pitch), fz = (float) (Math.cos(yaw) * Math.cos(pitch));
                float[] v = lookAt(fx, fy, fz);
                int w = Math.max(1, mc.getWindow().getWidth()), h = Math.max(1, mc.getWindow().getHeight());
                float fov = (float) Math.toRadians(mc.options.fov().get());
                float far = Math.max(mc.options.renderDistance().get() * 64f, (e.inner + e.extra + 2) * 24f);
                float[] p = perspective(fov, (float) w / h, 0.05f, far);

                GL20.glUseProgram(program);
                GL20.glUniformMatrix4fv(uV, false, v);
                GL20.glUniformMatrix4fv(uP, false, p);
                GL20.glUniform3f(uCam, (float) px, (float) py, (float) pz);
                float outerB = (e.inner + e.extra) * 16f;
                GL20.glUniform1f(uFogS, Math.max(e.inner * 16f, outerB * 0.5f));
                GL20.glUniform1f(uFogE, outerB);
                GL20.glUniform3f(uFogC, 0.72f, 0.82f, 1.0f);
                GL11.glEnable(GL11.GL_DEPTH_TEST);
                GL11.glDepthFunc(GL11.GL_LEQUAL);
                GL11.glDepthMask(true);
                GL11.glDisable(GL11.GL_CULL_FACE);
                GL11.glDisable(GL11.GL_BLEND);
                GL30.glBindVertexArray(vao);
                GL31.glDrawArraysInstanced(GL11.GL_TRIANGLES, 0, 30, count);
            }
            fails = 0;
        } catch (Throwable t) {
            lastError = t.getClass().getSimpleName() + ": " + String.valueOf(t.getMessage());
            if (lastError.length() > 120) lastError = lastError.substring(0, 120);
            if (++fails >= 3) {
                dead = true;
                LodMod.LOG.error("[gpulod] renderer dimatikan (fallback aman): {}", t.toString());
            }
        } finally {
            if (saved) {
                try {
                    GL30.glBindVertexArray(vaoB);
                    GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, arr);
                    GL20.glUseProgram(prog);
                    GL11.glDepthFunc(depthFunc);
                    GL11.glDepthMask(mask);
                    if (depth) GL11.glEnable(GL11.GL_DEPTH_TEST); else GL11.glDisable(GL11.GL_DEPTH_TEST);
                    if (cull) GL11.glEnable(GL11.GL_CULL_FACE); else GL11.glDisable(GL11.GL_CULL_FACE);
                    if (blend) GL11.glEnable(GL11.GL_BLEND); else GL11.glDisable(GL11.GL_BLEND);
                } catch (Throwable ignored) { }
            }
        }
    }

    private static float[] lookAt(float fx, float fy, float fz) {
        // s = f x up(0,1,0)
        float sx = -fz, sy = 0f, sz = fx;
        float sl = (float) Math.sqrt(sx * sx + sz * sz);
        if (sl < 1e-6f) { sx = 1f; sz = 0f; sl = 1f; }
        sx /= sl; sz /= sl;
        // u = s x f
        float ux = sy * fz - sz * fy, uy = sz * fx - sx * fz, uz = sx * fy - sy * fx;
        return new float[]{
            sx, ux, -fx, 0,
            sy, uy, -fy, 0,
            sz, uz, -fz, 0,
            0, 0, 0, 1};
    }

    private static float[] perspective(float fovY, float aspect, float n, float f) {
        float t = (float) (1.0 / Math.tan(fovY / 2));
        return new float[]{
            t / aspect, 0, 0, 0,
            0, t, 0, 0,
            0, 0, (f + n) / (n - f), -1,
            0, 0, 2 * f * n / (n - f), 0};
    }
}
