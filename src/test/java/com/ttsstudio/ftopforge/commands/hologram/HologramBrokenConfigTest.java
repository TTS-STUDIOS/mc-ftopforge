package com.ttsstudio.ftopforge.commands.hologram;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HologramBrokenConfigTest {

    @Test
    void shippedConfigWithAMistakeIsNotRewritten(@TempDir Path tmp) throws Exception {
        File file = tmp.resolve("config.yml").toFile();
        byte[] shipped = Files.readAllBytes(new File("src/main/resources/config.yml").toPath());
        String broken = "oops: [\n" + new String(shipped, StandardCharsets.UTF_8);
        Files.write(file.toPath(), broken.getBytes(StandardCharsets.UTF_8));
        HologramConfigWriter w = new HologramConfigWriter(new YamlConfiguration(), file, tmp.toFile());
        assertFalse(w.writeEnabled(false));
        assertFalse(w.writeLocation("world", 1, 2, 3));
        assertTrue(w.brokenLine().matches("\\d+"));
        assertArrayEquals(broken.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(file.toPath()));
        Files.write(file.toPath(), shipped);
        assertTrue(w.writeEnabled(false));
        long comments = new String(shipped, StandardCharsets.UTF_8).chars().filter(c -> c == '#').count();
        String after = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        assertEquals(comments, after.chars().filter(c -> c == '#').count());
        assertFalse(YamlConfiguration.loadConfiguration(file).getBoolean("holograms.enabled", true));
    }
}
