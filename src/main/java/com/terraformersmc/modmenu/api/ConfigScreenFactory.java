package com.terraformersmc.modmenu.api;

import net.minecraft.client.gui.screens.Screen;

/** STUB hanya untuk kompilasi. Tidak ikut masuk jar (lihat build.gradle); kelas asli dari Mod Menu dipakai saat runtime. */
@FunctionalInterface
public interface ConfigScreenFactory<S extends Screen> {
    S create(Screen parent);
}
