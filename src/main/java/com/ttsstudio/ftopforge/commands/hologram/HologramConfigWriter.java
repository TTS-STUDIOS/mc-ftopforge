package com.ttsstudio.ftopforge.commands.hologram;

import com.ttsstudio.ftopforge.config.ConfigEdit;
import java.util.function.Consumer;
import org.bukkit.configuration.file.FileConfiguration;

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

    public String brokenLine() {
        return ConfigEdit.brokenLine(cfgFile);
    }

    public synchronized boolean writeLocation(String world, double x, double y, double z) {
        return save(cfg -> {
            cfg.set("holograms.location.world", world);
            cfg.set("holograms.location.x", x);
            cfg.set("holograms.location.y", y);
            cfg.set("holograms.location.z", z);
        });
    }

    public synchronized boolean writeEnabled(boolean enabled) {
        return save(cfg -> cfg.set("holograms.enabled", enabled));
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

    private boolean save(Consumer<FileConfiguration> change) {
        if (brokenLine() != null) return false;
        ensureBackup();
        if (!ConfigEdit.edit(cfgFile, change).ok()) return false;
        change.accept(source.get());
        return true;
    }
}
