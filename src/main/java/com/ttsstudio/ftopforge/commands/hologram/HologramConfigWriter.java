package com.ttsstudio.ftopforge.commands.hologram;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

public final class HologramConfigWriter {

    private final java.util.function.Supplier<FileConfiguration> source;
    private final File cfgFile;
    private final File dataFolder;
    private boolean backupTakenThisProcess = false;
    private boolean backupJustCreated = false;

    public HologramConfigWriter(FileConfiguration cfg, File cfgFile, File dataFolder) {
        this(() -> cfg, cfgFile, dataFolder);
    }

    public HologramConfigWriter(java.util.function.Supplier<FileConfiguration> source, File cfgFile, File dataFolder) {
        this.source = source;
        this.cfgFile = cfgFile;
        this.dataFolder = dataFolder;
    }

    public synchronized boolean writeLocation(String world, double x, double y, double z) {
        ensureBackup();
        FileConfiguration cfg = source.get();
        cfg.set("holograms.location.world", world);
        cfg.set("holograms.location.x", x);
        cfg.set("holograms.location.y", y);
        cfg.set("holograms.location.z", z);
        return save(cfg);
    }

    public synchronized boolean writeEnabled(boolean enabled) {
        ensureBackup();
        FileConfiguration cfg = source.get();
        cfg.set("holograms.enabled", enabled);
        return save(cfg);
    }

    public synchronized boolean backupCreatedThisCall() {
        return backupTakenThisProcess && backupJustCreated;
    }

    private void ensureBackup() {
        backupJustCreated = false;
        if (backupTakenThisProcess) return;
        File bak = new File(dataFolder, "config.yml.bak");
        if (bak.exists()) {
            backupTakenThisProcess = true;
            return;
        }
        try {
            Files.copy(cfgFile.toPath(), bak.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
            backupTakenThisProcess = true;
            backupJustCreated = true;
        } catch (IOException ignored) {
        }
    }

    private boolean save(FileConfiguration cfg) {
        try {
            if (cfg instanceof YamlConfiguration) {
                ((YamlConfiguration) cfg).save(cfgFile);
            } else {
                cfg.save(cfgFile);
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
