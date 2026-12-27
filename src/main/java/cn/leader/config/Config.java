package cn.leader.config;

import cn.leader.ClientMeta;
import cn.leader.util.IMinecraft;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.regex.Pattern;

public abstract class Config implements IMinecraft {
    static final Path DIRECTORY = Path.of(ClientMeta.DIRECTORY, "configs");
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}_-]{1,48}");
    private static final Pattern RESERVED = Pattern.compile("(?i)con|prn|aux|nul|com[1-9]|lpt[1-9]");
    private final String name;

    protected Config(String name) {
        this.name = checkedName(name);
    }

    static String checkedName(String name) {
        if (name == null || !NAME.matcher(name).matches() || RESERVED.matcher(name).matches()) {
            throw new IllegalArgumentException("配置名可用 1 至 48 个字母、汉字、数字、下划线或短横线，请避开系统保留名");
        }
        return name;
    }

    public abstract void save() throws IOException;
    public abstract void load() throws IOException;

    public String getName() {
        return name;
    }

    public File getFile() {
        return DIRECTORY.resolve(name + ".json").toFile();
    }
}
