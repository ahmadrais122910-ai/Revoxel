package com.gpulod;

import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.Consumer;

/** Semua komunikasi ke mod lain / Fabric API lewat refleksi berpelindung try-catch. */
public final class Bridge {
    private Bridge() { }

    public static boolean has(String id) {
        try { return FabricLoader.getInstance().isModLoaded(id); } catch (Throwable t) { return false; }
    }

    // ---- Iris ----
    public static boolean shaderActive() {
        if (!has("iris")) return false;
        try {
            Class<?> c = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object api = c.getMethod("getInstance").invoke(null);
            return (boolean) c.getMethod("isShaderPackInUse").invoke(api);
        } catch (Throwable t) { return false; }
    }

    // ---- Adrium ----
    public record AdriumView(boolean present, boolean enabled, boolean scaleUnderShader, int shaderMaxChunks) {
        static final AdriumView NONE = new AdriumView(false, false, false, 0);
    }

    public static AdriumView adrium() {
        if (!has("adrium")) return AdriumView.NONE;
        try {
            Class<?> mgr = Class.forName("com.adrium.opt.AdriumConfigManager");
            Object cfg = mgr.getMethod("get").invoke(null);
            Class<?> c = cfg.getClass();
            boolean en = c.getField("enabled").getBoolean(cfg);
            boolean sc = c.getField("enableShaderRenderDistanceScale").getBoolean(cfg);
            int mx = c.getField("shaderMaxRenderDistanceChunks").getInt(cfg);
            return new AdriumView(true, en, sc, mx);
        } catch (Throwable t) { return new AdriumView(true, false, false, 0); }
    }

    // ---- Event Fabric API via Proxy (tanpa dependensi kompilasi) ----
    public static boolean hook(String cls, String field, String nested, Consumer<Object[]> handler) {
        try {
            Class<?> c = Class.forName(cls);
            Object ev = c.getField(field).get(null);
            Class<?> iface = null;
            for (Class<?> n : c.getClasses()) if (n.getSimpleName().equals(nested)) iface = n;
            if (iface == null) return false;
            Object proxy = Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, (p, m, a) -> {
                switch (m.getName()) {
                    case "hashCode": return System.identityHashCode(p);
                    case "equals": return p == a[0];
                    case "toString": return "gpulod-proxy";
                    default: break;
                }
                try { handler.accept(a == null ? new Object[0] : a); } catch (Throwable ignored) { }
                return null;
            });
            Method reg = Class.forName("net.fabricmc.fabric.api.event.Event").getMethod("register", Object.class);
            reg.invoke(ev, proxy);
            return true;
        } catch (Throwable t) { return false; }
    }
}
