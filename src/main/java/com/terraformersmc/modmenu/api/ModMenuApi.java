package com.terraformersmc.modmenu.api;

/** STUB hanya untuk kompilasi. Tidak ikut masuk jar. */
public interface ModMenuApi {
    default ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> null;
    }
}
