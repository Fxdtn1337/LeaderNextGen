package cn.leader.ui.hud;

import cn.leader.module.impl.visual.ClickGUI;
import cn.leader.util.misc.KeyUtil;
import cn.leader.util.render.MonolithTheme;
import net.minecraft.client.gui.screens.ChatScreen;
import org.jetbrains.skija.Canvas;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

public final class MonolithKeybinds extends Drag {
    private final Map<Integer, String> keys = new HashMap<>();

    public MonolithKeybinds() {
        super("Keybinds");
        percentX = 0.007F;
        percentY = 0.07F;
        width = height = 0F;
    }

    @Override
    public void render(Canvas canvas) {
        var rows = new ArrayList<MonolithTable.Row>();
        for (var module : instance.getModuleManager().getModuleMap().values()) {
            if (module.getKey() <= 0 || module instanceof ClickGUI || module.isHidden()) continue;
            String key = keys.computeIfAbsent(module.getKey(), code -> "[" + KeyUtil.getKeyName(code) + "]");
            rows.add(new MonolithTable.Row(module.getName(), key,
                    module.isEnabled() ? MonolithTheme.TEAL : MonolithTheme.TEXT));
        }
        if (rows.isEmpty() && !(mc.gui.screen() instanceof ChatScreen)) {
            width = height = 0F;
            return;
        }
        MonolithTable.draw(this, canvas, MonolithTable.Icon.KEYBOARD, getName(), rows, true, true);
    }
}
