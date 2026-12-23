package com.ttsstudio.ftopforge.config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.configuration.file.FileConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class LastGoodConfigTest {

    private static final String GOOD = "language: en\nstorage:\n  type: \"mysql\"\n";
    private static final String BROKEN = "language: en\nstorage:\n  type: \"mysql\n";

    @TempDir Path folder;
    private final List<String> said = new ArrayList<>();

    private FileConfiguration check(String text) throws Exception {
        Files.write(folder.resolve("config.yml"), text.getBytes(StandardCharsets.UTF_8));
        return LastGoodConfig.check(folder.toFile(), null, said::add);
    }

    @Test
    void aMistakeKeepsTheLastSettingsThatWorked() throws Exception {
        assertNull(check(GOOD));
        FileConfiguration kept = check(BROKEN);
        assertEquals("mysql", kept.getString("storage.type"));
        assertNull(LastGoodConfig.lockedAt(folder.toFile()));
        assertEquals(BROKEN, new String(Files.readAllBytes(folder.resolve("config.yml")), StandardCharsets.UTF_8));
        assertTrue(said.get(0).contains("line 3"), said.toString());
    }

    @Test
    void withoutACopyThePluginStaysOff() throws Exception {
        File empty = folder.toFile();
        assertNull(LastGoodConfig.lockedAt(empty));
        assertNull(check(BROKEN));
        assertEquals("3", LastGoodConfig.lockedAt(empty));
    }
}
