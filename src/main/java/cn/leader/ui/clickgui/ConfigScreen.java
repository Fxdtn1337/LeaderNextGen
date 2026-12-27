package cn.leader.ui.clickgui;

import cn.leader.Client;
import cn.leader.config.ConfigManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class ConfigScreen extends Screen {
    private final ConfigManager manager = Client.instance.getConfigManager();
    private final Screen parent;
    private final List<Button> rows = new ArrayList<>();
    private List<String> names = List.of();
    private Button prev, next, save, load, rename, delete;
    private EditBox input;
    private String selected, confirm;
    private String status = "命名方案仅在手动保存时更新";
    private boolean failed;
    private int page, top, left, panel;

    public ConfigScreen(Screen parent) {
        super(Component.literal("参数管理"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        rows.clear();
        panel = Math.min(310, width - 20);
        left = (width - panel) / 2;
        int count = Math.clamp((height - 144) / 22, 1, 6);
        top = Math.max(2, (height - 142 - count * 22) / 2);
        int y = top + 20;
        for (int i = 0; i < count; i++) {
            int row = i;
            rows.add(button("", left, y, panel, () -> select(names.get(page * rows.size() + row))));
            y += 22;
        }
        prev = button("上一页", left, y, 64, () -> changePage(-1));
        next = button("下一页", left + panel - 64, y, 64, () -> changePage(1));
        y += 25;
        input = addRenderableWidget(new EditBox(font, left, y, panel, 19, Component.literal("配置名")));
        input.setMaxLength(48);
        input.setHint(Component.literal("输入方案名，或点选上方已有方案"));
        input.setResponder(name -> { confirm = null; updateButtons(); });
        y += 23;
        int col = (panel - 9) / 4;
        save = button("保存", left, y, col, () -> act("save"));
        load = button("加载", left + col + 3, y, col, () -> act("load"));
        rename = button("重命名", left + 2 * (col + 3), y, col, () -> act("rename"));
        delete = button("删除", left + 3 * (col + 3), y, panel - 3 * (col + 3), () -> act("delete"));
        button("返回", left, y + 39, panel, this::onClose);
        refresh(selected);
    }

    private Button button(String text, int x, int y, int w, Runnable click) {
        return addRenderableWidget(Button.builder(Component.literal(text), ignored -> click.run())
                .bounds(x, y, w, 20).build());
    }

    private void changePage(int delta) {
        page += delta;
        select(null);
    }

    private void refresh(String name) {
        try {
            names = manager.names();
        } catch (IOException ex) {
            status = "无法读取配置目录";
            failed = true;
            names = List.of();
        }
        String match = names.stream().filter(n -> n.equalsIgnoreCase(name)).findFirst().orElse(null);
        page = match == null ? Math.min(page, pages() - 1) : names.indexOf(match) / rows.size();
        select(match);
    }

    private int pages() {
        return Math.max(1, Math.ceilDiv(names.size(), rows.size()));
    }

    private void select(String name) {
        selected = name;
        confirm = null;
        input.setValue(name == null ? "" : name);
        updateButtons();
    }

    private void updateButtons() {
        if (save == null) return;
        for (int i = 0; i < rows.size(); i++) {
            Button row = rows.get(i);
            int index = page * rows.size() + i;
            row.visible = index < names.size();
            if (row.visible) {
                String name = names.get(index);
                row.setMessage(Component.literal((name.equals(selected) ? "▶ " : "") + font.plainSubstrByWidth(name, panel - 28)));
            }
        }
        prev.active = page > 0;
        next.active = page + 1 < pages();
        String name = input.getValue();
        boolean unchanged = selected != null && selected.equalsIgnoreCase(name);
        save.active = !name.isBlank();
        load.active = unchanged;
        delete.active = unchanged && !ConfigManager.isDefault(selected);
        rename.active = selected != null && !ConfigManager.isDefault(selected) && !unchanged && save.active;
        save.setMessage(Component.literal("save".equals(confirm) ? "确认覆盖" : "保存"));
        delete.setMessage(Component.literal("delete".equals(confirm) ? "确认删除" : "删除"));
    }

    private void act(String action) {
        String name = input.getValue();
        failed = false;
        if (!action.equals(confirm) && (action.equals("delete")
                || action.equals("save") && names.stream().anyMatch(name::equalsIgnoreCase))) {
            confirm = action;
            status = (action.equals("delete") ? "再次点击删除 " : "再次点击覆盖 ") + name;
            updateButtons();
            return;
        }
        confirm = null;
        try {
            switch (action) {
                case "load" -> { manager.load(name); status = "已加载 " + name; }
                case "save" -> { manager.save(name); status = "已保存 " + name; }
                case "rename" -> { manager.rename(selected, name); status = "已重命名为 " + name; }
                case "delete" -> { manager.delete(name); status = "已删除 " + name; }
                default -> throw new IllegalArgumentException(action);
            }
            refresh(name);
        } catch (IOException | IllegalArgumentException ex) {
            failed = true;
            status = ex.getMessage();
            updateButtons();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int x, int y, float delta) {
        super.extractRenderState(context, x, y, delta);
        context.centeredText(font, title, width / 2, top + 3, 0xFFFFFFFF);
        if (names.isEmpty()) context.centeredText(font, Component.literal("还没有已保存的配置"), width / 2, top + 26, 0xFFCCCCCC);
        int pagerY = top + 20 + rows.size() * 22;
        context.centeredText(font, Component.literal((page + 1) + " / " + pages()), width / 2, pagerY + 6, 0xFFDDDDDD);
        context.centeredText(font, Component.literal(font.plainSubstrByWidth(status, panel)), width / 2,
                pagerY + 73, failed ? 0xFFFF8888 : 0xFFAADFFF);
    }

    @Override
    public void onClose() {
        minecraft.setScreenAndShow(parent);
    }
}
