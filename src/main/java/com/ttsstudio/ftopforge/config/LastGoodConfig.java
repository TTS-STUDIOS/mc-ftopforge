package com.ttsstudio.ftopforge.config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

public final class LastGoodConfig {

    static final String COPY = "config-last-good.yml";

    private LastGoodConfig() {}

    public static FileConfiguration check(File dataFolder, Configuration defaults, Consumer<String> warn) {
        Path file = new File(dataFolder, "config.yml").toPath();
        Path copy = copyOf(dataFolder);
        if (!Files.isRegularFile(file)) return null;
        String broken = ConfigEdit.brokenLine(file.toFile());
        if (broken == null) {
            try {
                String text = read(file);
                if (!Files.isRegularFile(copy) || !read(copy).equals(text)) ConfigEdit.write(copy.toFile(), text);
            } catch (IOException e) {
                warn.accept("Could not keep a copy of config.yml in backups/" + COPY + ": " + e);
            }
            return null;
        }
        if (usable(copy)) {
            try {
                YamlConfiguration good = new YamlConfiguration();
                good.loadFromString(read(copy));
                if (defaults != null) good.setDefaults(defaults);
                warn.accept("config.yml has a mistake near line " + broken + ": running with the last settings that worked"
                    + " (backups/" + COPY + "). Fix it and run /ftopforge reload.");
                return good;
            } catch (IOException | InvalidConfigurationException e) {
                warn.accept("backups/" + COPY + " could not be read: " + e.getMessage());
            }
        }
        warn.accept("config.yml has a mistake near line " + broken + ": none of your settings could be read."
            + " Fix it and restart the server.");
        return null;
    }

    public static String lockedAt(File dataFolder) {
        return usable(copyOf(dataFolder)) ? null : ConfigEdit.brokenLine(new File(dataFolder, "config.yml"));
    }

    private static Path copyOf(File dataFolder) {
        return dataFolder.toPath().resolve("backups").resolve(COPY);
    }

    private static boolean usable(Path copy) {
        return Files.isRegularFile(copy) && ConfigEdit.brokenLine(copy.toFile()) == null;
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
