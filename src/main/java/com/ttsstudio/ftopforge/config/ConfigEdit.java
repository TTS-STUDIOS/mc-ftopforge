package com.ttsstudio.ftopforge.config;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

public final class ConfigEdit {

    public enum Status { SAVED, UNCHANGED, BROKEN, FAILED }

    public static final class Result {
        private final Status status;
        private final String detail;

        private Result(Status status, String detail) {
            this.status = status;
            this.detail = detail;
        }

        public Status status() { return status; }
        public boolean ok() { return status == Status.SAVED || status == Status.UNCHANGED; }
        public boolean broken() { return status == Status.BROKEN; }
        public String line() { return status == Status.BROKEN ? detail : "?"; }
        public String detail() { return detail; }
    }

    private static final Pattern LINE = Pattern.compile("line (\\d+)");

    private ConfigEdit() {}

    public static File configFile(Plugin plugin) {
        return new File(plugin.getDataFolder(), "config.yml");
    }

    public static String brokenLine(Plugin plugin) {
        return brokenLine(configFile(plugin));
    }

    public static String brokenLine(File file) {
        if (!file.isFile()) return null;
        try {
            byte[] raw = Files.readAllBytes(file.toPath());
            String text = decode(raw);
            return text == null ? badByteLine(raw) : brokenLine(text);
        } catch (IOException ex) {
            return "?";
        }
    }

    static String brokenLine(String text) {
        try {
            new YamlConfiguration().loadFromString(text);
            return null;
        } catch (InvalidConfigurationException | RuntimeException ex) {
            String message = String.valueOf(ex.getMessage());
            Matcher line = LINE.matcher(message);
            if (!line.find()) return "?";
            String found = line.group(1);
            if (!message.contains("while parsing a block")) return found;
            while (line.find()) found = line.group(1);
            int quote = YamlPatch.openQuote(text, Integer.parseInt(found));
            return quote > 0 ? String.valueOf(quote) : found;
        }
    }

    public static Result edit(Plugin plugin, Consumer<FileConfiguration> change) {
        File file = configFile(plugin);
        Result result = edit(file, change);
        if (result.broken()) {
            plugin.getLogger().warning("config.yml has a mistake near line " + result.line()
                + ": nothing was changed. Fix it and reload the plugin.");
        } else if (result.status() == Status.FAILED) {
            plugin.getLogger().warning("Could not save config.yml: " + result.detail());
        } else {
            plugin.reloadConfig();
        }
        return result;
    }

    public static Result set(Plugin plugin, String path, Object value) {
        return edit(plugin, cfg -> cfg.set(path, value));
    }

    public static synchronized Result edit(File file, Consumer<FileConfiguration> change) {
        try {
            String text = "";
            if (file.isFile()) {
                byte[] raw = Files.readAllBytes(file.toPath());
                text = decode(raw);
                if (text == null) return new Result(Status.BROKEN, badByteLine(raw));
            }
            String broken = brokenLine(text);
            if (broken != null) return new Result(Status.BROKEN, broken);
            YamlConfiguration wanted = new YamlConfiguration();
            wanted.loadFromString(text);
            Map<String, Object> before = leaves(wanted);
            change.accept(wanted);
            Map<String, Object> changes = diff(before, leaves(wanted));
            if (changes.isEmpty()) return new Result(Status.UNCHANGED, "");
            write(file, rewrite(text, changes, wanted));
            return new Result(Status.SAVED, "");
        } catch (IOException | InvalidConfigurationException ex) {
            return new Result(Status.FAILED, String.valueOf(ex.getMessage()));
        }
    }

    static Map<String, Object> leaves(ConfigurationSection section) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String key : section.getKeys(true)) {
            if (!section.isConfigurationSection(key)) out.put(key, section.get(key));
            else if (section.getConfigurationSection(key).getKeys(false).isEmpty()) out.put(key, new LinkedHashMap<>());
        }
        return out;
    }

    static Map<String, Object> diff(Map<String, Object> before, Map<String, Object> after) {
        Map<String, Object> changes = new LinkedHashMap<>();
        for (String key : before.keySet()) {
            if (!after.containsKey(key)) changes.put(key, null);
        }
        for (Map.Entry<String, Object> e : after.entrySet()) {
            Object old = before.get(e.getKey());
            if (!before.containsKey(e.getKey()) || !same(old, e.getValue())) changes.put(e.getKey(), e.getValue());
        }
        return changes;
    }

    private static boolean same(Object a, Object b) {
        if (a == null || b == null) return a == b;
        if (a instanceof String != b instanceof String) return false;
        return a.equals(b) || String.valueOf(a).equals(String.valueOf(b));
    }

    static String rewrite(String text, Map<String, Object> changes, YamlConfiguration wanted) {
        String patched = YamlPatch.patch(text, changes);
        if (patched != null) {
            try {
                YamlConfiguration check = new YamlConfiguration();
                check.loadFromString(patched);
                if (diff(leaves(check), leaves(wanted)).isEmpty()) return patched;
            } catch (InvalidConfigurationException | RuntimeException unusable) {
                return wanted.saveToString();
            }
        }
        return wanted.saveToString();
    }

    private static void write(File file, String text) throws IOException {
        Path target = file.toPath();
        if (Files.exists(target)) target = target.toRealPath();
        else if (target.getParent() != null) Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(tmp, text.getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String decode(byte[] raw) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();
        } catch (java.nio.charset.CharacterCodingException ex) {
            return null;
        }
    }

    private static String badByteLine(byte[] raw) {
        ByteBuffer in = ByteBuffer.wrap(raw);
        CoderResult end = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .decode(in, CharBuffer.allocate(raw.length + 1), true);
        if (!end.isError()) return "?";
        int line = 1;
        for (int i = 0; i < in.position(); i++) if (raw[i] == '\n') line++;
        return String.valueOf(line);
    }
}
