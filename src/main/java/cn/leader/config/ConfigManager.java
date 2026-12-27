package cn.leader.config;

import cn.leader.Client;
import cn.leader.config.impl.ModuleConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class ConfigManager {
    private final ModuleConfig defaults = new ModuleConfig();
    private boolean protectDefault;

    public ConfigManager() {
        loadAll();
    }

    // Scan on demand so imported profiles appear without restarting the client.
    public List<String> names() throws IOException {
        Files.createDirectories(Config.DIRECTORY);
        List<String> result = new ArrayList<>();
        try (var files = Files.newDirectoryStream(Config.DIRECTORY, "*.json")) {
            for (var file : files) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
                String name = file.getFileName().toString();
                try {
                    result.add(Config.checkedName(name.substring(0, name.length() - 5)));
                } catch (IllegalArgumentException ignored) {
                    // Unrelated files in the directory are not managed profiles.
                }
            }
        }
        result.sort(Comparator.comparing((String s) -> !isDefault(s)).thenComparing(String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    public static boolean isDefault(String name) {
        return "default".equalsIgnoreCase(name);
    }

    private ModuleConfig resolve(String name, boolean existing) throws IOException {
        Config.checkedName(name);
        for (String saved : names()) {
            if (saved.equalsIgnoreCase(name)) return new ModuleConfig(saved);
        }
        if (existing) throw new IOException("找不到配置 " + name);
        return isDefault(name) ? defaults : new ModuleConfig(name);
    }

    public void save(String name) throws IOException {
        resolve(name, false).save();
        if (isDefault(name)) protectDefault = false;
    }

    public void load(String name) throws IOException {
        resolve(name, true).load();
        if (isDefault(name)) protectDefault = false;
    }

    public void rename(String oldName, String newName) throws IOException {
        if (isDefault(oldName) || isDefault(newName)) throw new IOException("默认配置不能重命名或替换");
        var source = resolve(oldName, true);
        var target = resolve(newName, false);
        if (target.getFile().exists()) throw new IOException("配置已存在 " + newName);
        Files.move(source.getFile().toPath(), target.getFile().toPath());
    }

    public void delete(String name) throws IOException {
        if (isDefault(name)) throw new IOException("不能删除默认配置");
        Files.delete(resolve(name, true).getFile().toPath());
    }

    // GUI autosaves and shutdown update only the working copy.
    public void saveAll() {
        if (protectDefault) return;
        try {
            defaults.save();
        } catch (IOException | RuntimeException ex) {
            Client.logger.warn("Could not save default config", ex);
        }
    }

    public void loadAll() {
        if (!defaults.getFile().exists()) return;
        try {
            defaults.load();
            protectDefault = false;
        } catch (IOException | RuntimeException ex) {
            protectDefault = true;
            Client.logger.warn("Could not read default config. Automatic overwrite disabled.", ex);
        }
    }
}
