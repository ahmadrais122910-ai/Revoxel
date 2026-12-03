package com.gpulod;

import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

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
    private static Object proxyFor(Class<?> iface, Consumer<Object[]> handler) {
        return Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, (p, m, a) -> {
            switch (m.getName()) {
                case "hashCode": return System.identityHashCode(p);
                case "equals": return p == a[0];
                case "toString": return "gpulod-proxy";
                default: break;
            }
            try { handler.accept(a == null ? new Object[0] : a); } catch (Throwable ignored) { }
            return null;
        });
    }

    /** Daftarkan handler ke field Event<T> memakai tipe generik T (tidak perlu menebak nama interface). */
    public static boolean register(Field f, Consumer<Object[]> handler) {
        try {
            Object ev = f.get(null);
            Type gt = f.getGenericType();
            Class<?> iface = null;
            if (gt instanceof ParameterizedType pt) {
                Type a = pt.getActualTypeArguments()[0];
                if (a instanceof Class<?> c) iface = c;
                else if (a instanceof ParameterizedType p2 && p2.getRawType() instanceof Class<?> c2) iface = c2;
            }
            if (iface == null || !iface.isInterface()) return false;
            Method reg = Class.forName("net.fabricmc.fabric.api.event.Event").getMethod("register", Object.class);
            reg.invoke(ev, proxyFor(iface, handler));
            return true;
        } catch (Throwable t) { return false; }
    }

    public static boolean hook(String cls, String field, Consumer<Object[]> handler) {
        try { return register(Class.forName(cls).getField(field), handler); } catch (Throwable t) { return false; }
    }

    public static String eventList = "";

    /** Cari event render Fabric API yang ada (nama berbeda antar versi) dan pasang handler. */
    public static String hookRender(Consumer<Object[]> handler) {
        List<String> names = new ArrayList<>();
        String base = "net.fabricmc.fabric.api.client.rendering.v1.";
        names.add(base + "LevelRenderEvents");
        names.add(base + "WorldRenderEvents");
        try {
            var opt = FabricLoader.getInstance().getModContainer("fabric-rendering-v1");
            if (opt.isPresent()) {
                for (Path root : opt.get().getRootPaths()) {
                    Path dir = root.resolve("net/fabricmc/fabric/api/client/rendering/v1");
                    if (!Files.isDirectory(dir)) continue;
                    try (Stream<Path> s = Files.list(dir)) {
                        s.forEach(p -> {
                            String n = p.getFileName().toString();
                            if (n.endsWith("Events.class") && !n.contains("$")) {
                                String full = base + n.substring(0, n.length() - 6);
                                if (!names.contains(full)) names.add(full);
                            }
                        });
                    }
                }
            }
        } catch (Throwable ignored) { }

        List<Field> fields = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        Class<?> evCls;
        try { evCls = Class.forName("net.fabricmc.fabric.api.event.Event"); } catch (Throwable t) { eventList = "Fabric API tidak ada"; return null; }
        for (String n : names) {
            try {
                Class<?> c = Class.forName(n);
                for (Field f : c.getFields()) {
                    if (Modifier.isStatic(f.getModifiers()) && evCls.isAssignableFrom(f.getType())) {
                        fields.add(f);
                        sb.append(c.getSimpleName()).append('.').append(f.getName()).append(' ');
                    }
                }
            } catch (Throwable ignored) { }
        }
        eventList = sb.toString().trim();
        LodMod.LOG.info("[gpulod] event render tersedia: {}", eventList.isEmpty() ? "(tidak ada)" : eventList);
        String[] prio = {"AFTER_TRANSLUCENT", "AFTER_ENTITIES", "AFTER_OPAQUE", "AFTER_TERRAIN", "BEFORE_DEBUG", "END", "LAST", "AFTER"};
        for (String p : prio) {
            for (Field f : fields) {
                if (f.getName().contains(p) && register(f, handler)) {
                    return f.getDeclaringClass().getSimpleName() + "." + f.getName();
                }
            }
        }
        return null;
    }
}
