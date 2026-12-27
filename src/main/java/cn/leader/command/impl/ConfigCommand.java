package cn.leader.command.impl;

import cn.leader.Client;
import cn.leader.command.Command;
import cn.leader.ui.clickgui.ConfigScreen;
import cn.leader.util.Util;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

public final class ConfigCommand extends Command {
    private static final List<String> ACTIONS = List.of("open", "list", "save", "load", "rename", "delete");

    public ConfigCommand() {
        super(".cfg [open/list/save/load/rename/delete] [name] [newName]", "config", "cfg");
    }

    @Override
    public void execute(String[] args) {
        var manager = Client.instance.getConfigManager();
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "open";
        String name = args.length > 2 ? args[2] : "default";
        int expected = switch (action) {
            case "rename" -> 4;
            case "delete" -> 3;
            case "save", "load" -> args.length == 2 ? 2 : 3;
            default -> args.length == 1 ? 1 : 2;
        };
        if (args.length != expected) {
            Util.log(getUsage());
            return;
        }
        try {
            switch (action) {
                case "open" -> {
                    var mc = Minecraft.getInstance();
                    mc.schedule(() -> mc.setScreenAndShow(new ConfigScreen(null)));
                }
                case "list" -> {
                    List<String> names = manager.names();
                    Util.log(names.isEmpty() ? "还没有已保存的配置" : String.join(", ", names));
                }
                case "save" -> {
                    manager.save(name);
                    Util.log("已保存配置 " + name);
                }
                case "load" -> {
                    manager.load(name);
                    Util.log("已加载配置 " + name);
                }
                case "rename" -> {
                    manager.rename(name, args[3]);
                    Util.log("已重命名为 " + args[3]);
                }
                case "delete" -> {
                    manager.delete(name);
                    Util.log("已删除配置 " + name);
                }
                default -> Util.log(getUsage());
            }
        } catch (IOException | IllegalArgumentException ex) {
            Util.log(ChatFormatting.RED + ex.getMessage());
        }
    }

    @Override
    public List<String> getCompletions(String[] args) {
        if (args.length == 2) return ACTIONS;
        if (args.length == 3) {
            try {
                return Client.instance.getConfigManager().names();
            } catch (IOException ignored) {
                return List.of();
            }
        }
        return List.of();
    }
}
