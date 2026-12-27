package cn.leader.ui.clickgui;

import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.visual.PostProcessing;
import cn.leader.module.value.Value;
import cn.leader.module.value.impl.*;
import cn.leader.ui.clickgui.components.ValueComponent;
import cn.leader.ui.clickgui.components.impl.NumberComponent;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.util.misc.KeyUtil;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.SkiaRender;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Rect;

import java.util.*;

import static cn.leader.util.render.MonolithTheme.*;

/** Local coordinates are shared by the rendered controls and pointer events. */
final class MonolithClickGUI {
    private static final float W = 510, H = 312, TOP = 35, LIST_TOP = 26, ROW = 30.75F, COL = 168;
    private static final float TITLE = 10.5F, MODULE = 8.45F, CAPTION = 7F, DESCRIPTION = 6.8F;
    private static final Category[] TABS = {Category.Combat, Category.Movement, Category.Visual,
            Category.Player, Category.Misc, Category.Client};
    private static final int FIELD = 0x36000000;
    private final List<Module> all = new ArrayList<>();
    private final Map<Module, String> names = new IdentityHashMap<>();
    private final Map<Value, Runnable> undo = new IdentityHashMap<>();
    private final Map<String, List<ValueComponent>> groups = new LinkedHashMap<>();
    private final List<Cell> cells = new ArrayList<>();
    private final List<Section> sections = new ArrayList<>();
    private final Map<Category, Module> last = new EnumMap<>(Category.class);
    private Category category = Category.Combat;
    private List<Module> entries = List.of();
    private Module selected;
    private float left, top, scale = 1, listScroll, scroll, limit;
    private boolean focused;
    private String query = "";
    private String hint;
    private ModeValue popup;
    private float popupX, popupY;
    private int firstOption;
    private static final float OPTION_HEIGHT = 17, MENU_WIDTH = 100;
    private record Cell(ValueComponent control, float x, float y, float height) {}
    private record Section(String title, float x, float y, float height, List<ValueComponent> controls) {}

    MonolithClickGUI(Iterable<Module> modules) {
        for (var module : modules) {
            all.add(module);
            names.put(module, displayName(module.getName()));
        }
        all.sort(Comparator.comparing(names::get, String.CASE_INSENSITIVE_ORDER));
        all.stream().filter(m -> m.getName().equalsIgnoreCase("KillAura")).findFirst()
                .ifPresent(m -> last.put(m.getCategory(), m));
        search("");
    }

    void focusSearch() { closePopup(); focused = true; }
    void blurSearch() { focused = false; }
    boolean searching() { return focused; }
    String query() { return query; }
    boolean closePopup() {
        if (popup == null) return false;
        popup = null;
        return true;
    }

    void dismiss() {
        release(0);
        closePopup();
        focused = false;
        undo.clear();
        if (!query.isEmpty()) search("");
    }

    void search(String text) {
        query = text;
        String key = text.toLowerCase(Locale.ROOT).replace(" ", "");
        entries = all.stream().filter(m -> key.isEmpty() ? m.getCategory() == category
                : m.getName().toLowerCase(Locale.ROOT).contains(key)).toList();
        listScroll = 0;
        Module preferred = key.isEmpty() ? last.get(category) : selected;
        select(entries.contains(preferred) ? preferred : entries.stream().findFirst().orElse(null));
        if (selected != null) listScroll = Math.max(0, (entries.indexOf(selected) + 1) * ROW - (H - LIST_TOP));
    }

    private void select(Module module) {
        release(0);
        closePopup();
        selected = module;
        scroll = 0;
        cells.clear();
        groups.clear();
        if (module == null) return;
        last.put(module.getCategory(), module);
        if (module.getName().equalsIgnoreCase("KillAura")) {
            for (String title : List.of("Attack", "Rotation", "AutoBlock", "Target"))
                groups.put(title, new ArrayList<>());
        }
        for (var control : ValueComponent.createAll(module.getValues())) {
            String group = groupFor(module, control.getValue());
            groups.computeIfAbsent(group, k -> new ArrayList<>()).add(control);
        }
        for (var controls : groups.values()) {
            for (int i = 1; i < controls.size(); i++) {
                if (controls.get(i - 1).getValue() instanceof NumberValue min
                        && controls.get(i).getValue() instanceof NumberValue max
                        && min.getName().equals("CPS Min") && max.getName().equals("CPS Max")
                        && min.getMin() == max.getMin() && min.getMax() == max.getMax()) {
                    controls.set(i - 1, new MonolithRange(min, max));
                    controls.remove(i);
                }
            }
        }
    }

    private static String groupFor(Module module, Value value) {
        String key = value.getName().toLowerCase(Locale.ROOT);
        if (module.getName().equalsIgnoreCase("KillAura")) {
            if (key.equals("rotation range")) return "Attack";
            if (key.contains("rotation") || key.equals("move fix")) return "Rotation";
            if (key.contains("block") || key.contains("right click") || key.contains("predict")) return "AutoBlock";
            if (key.equals("sort") || key.contains("player")) return "Target";
            return "Attack";
        }
        if (key.contains("color") || key.contains("theme") || key.contains("style") || value instanceof ColorValue)
            return "Appearance";
        if (key.contains("target") || key.contains("filter") || value instanceof MultiBoolValue) return "Filters";
        if (key.contains("rotation") || key.contains("angle")) return "Rotation";
        if (key.contains("delay") || key.contains("duration") || key.contains("speed")) return "Timing";
        if (value instanceof NumberValue) return module.getCategory() == Category.Visual ? "Adjustments" : "Parameters";
        if (value instanceof BoolValue) return module.getCategory() == Category.Visual ? "Visibility" : "Options";
        return "General";
    }

    private static Runnable snapshot(Value value) {
        if (value instanceof BoolValue v) {
            boolean old = v.getValue();
            return () -> v.setValue(old);
        }
        if (value instanceof NumberValue v) {
            float old = v.getValue();
            return () -> v.setValue(old);
        }
        if (value instanceof ModeValue v) {
            String old = v.getValue();
            return () -> v.setValue(old);
        }
        if (value instanceof ColorValue v) {
            float h = v.getHue(), s = v.getSaturation(), b = v.getBrightness();
            return () -> v.setHSB(h, s, b);
        }
        if (value instanceof MultiBoolValue v) {
            var children = v.getValues().stream().map(MonolithClickGUI::snapshot).toList();
            return () -> children.forEach(Runnable::run);
        }
        return () -> {};
    }

    private void layout() {
        cells.clear();
        sections.clear();
        float[] y = {TOP, TOP};
        int index = 0;
        for (var group : groups.entrySet()) {
            int column = index % 2;
            float x = 155 + column * 173;
            float start = y[column];
            float cursor = start + 22;
            for (ValueComponent control : group.getValue()) {
                Value value = control.getValue();
                if (!value.isVisible()) continue;
                undo.computeIfAbsent(value, MonolithClickGUI::snapshot);
                if (control instanceof MonolithRange range)
                    undo.computeIfAbsent(range.upper, MonolithClickGUI::snapshot);
                if (control instanceof NumberComponent number)
                    number.setRightColumn(column == 1);
                float height = control.getHeight();
                cells.add(new Cell(control, x + 4, cursor, height));
                cursor += height + (value instanceof NumberValue ? 5.75F : 6F);
            }
            if (cursor == start + 22) continue;
            sections.add(new Section(group.getKey(), x, start, cursor - start + 3, group.getValue()));
            y[column] = cursor + 8;
            index++;
        }
        limit = Math.max(0, Math.max(y[0], y[1]) - H + 3);
        scroll = Math.clamp(scroll, 0, limit);
    }

    void render(Canvas canvas, float w, float h, float mouseX, float mouseY, float progress, PostProcessing post,
                boolean frosted) {
        scale = Math.max(0.01F, Math.min(w * 0.88F / W, h * 0.816F / H));
        left = (w - W * scale) / 2F;
        top = (h - H * scale) / 2F + (1F - progress) * 8F;
        float mx = (mouseX - left) / scale, my = (mouseY - top) / scale;
        hint = null;
        if (post == null || post.isEnabled() && post.screenDim.getValue())
            SkiaRender.rect(canvas, 0, 0, w, h, SkiaRender.alpha(0x23030B09, progress));
        canvas.save();
        try {
            canvas.translate(left, top);
            canvas.scale(scale, scale);
            PanelRenderer.drawEffects(canvas, 0, 0, W, H, 6, progress, GOLD, false);
            SkiaRender.clipRoundRect(canvas, 0, 0, W, H, 6);
            MonolithTheme.glassTint(canvas, W, H, progress, frosted);
            layout();
            drawRail(canvas, mx, my);
            drawList(canvas, mx, my);
            drawDetails(canvas, mx, my);
            drawSearch(canvas, mx, my);
            if (popup != null) drawPopup(canvas, mx, my);
            else if (hint != null) {
                var font = medium(7.3F);
                float width = font.getStringWidth(hint) + 10;
                float x = Math.clamp(mx + 7, 3, Math.max(3, W - width - 3));
                float y = Math.clamp(my + 6, 3, H - 18);
                SkiaRender.roundRect(canvas, x, y, width, 15, 3, 0xF6091211);
                font.drawStringCenteredY(canvas, hint, x + 5, y + 7.5F, TEXT, false);
            }
        } finally {
            canvas.restore();
        }
    }

    private static float tabY(int i) {
        return i == TABS.length - 1 ? H - 20 : 46 + i * 24.5F;
    }

    private void drawRail(Canvas c, float mx, float my) {
        SkiaRender.rect(c, 0, 0, 36, H, 0x0B000000);
        emblem(c, 13, 13, 10, GOLD);
        for (int i = 0; i < TABS.length; i++) {
            float cy = tabY(i);
            boolean active = query.isEmpty() && category == TABS[i];
            boolean hover = inside(mx, my, 3, cy - 11, 30, 22);
            if (hover) {
                hint = TABS[i].getName();
                SkiaRender.roundRect(c, 7, cy - 10, 22, 20, 4, 0x0FFFFFFF);
            }
            if (active) {
                SkiaRender.blurredRoundRect(c, 3, cy - 6, 2, 12, 1, 6, 0x80FFBD40);
                SkiaRender.blurredRoundRect(c, 14, cy - 4, 8, 8, 4, 9, 0x54FFD05B);
                SkiaRender.roundRect(c, 3, cy - 6, 1.6F, 12, 0.8F, GOLD);
            }
            MonolithIcons.draw(c, TABS[i], 18, cy, active ? GOLD : TEXT);
        }
        boolean hover = inside(mx, my, 3, H - 56, 30, 22);
        if (hover) hint = "HUD";
        MonolithIcons.palette(c, 18, H - 45, hover ? GOLD : TEXT);
    }

    private void drawList(Canvas c, float mx, float my) {
        semibold(TITLE).drawStringCenteredY(c, query.isEmpty() ? category.getName() : "Results", 48, 17.5F, TEXT, false);
        c.save();
        try {
            c.clipRect(Rect.makeXYWH(38, LIST_TOP, 113, H - LIST_TOP));
            for (int i = 0; i < entries.size(); i++) {
                float y = LIST_TOP + i * ROW - listScroll;
                if (y + ROW <= LIST_TOP || y >= H) continue;
                Module m = entries.get(i);
                boolean hover = inside(mx, my, 40, y, 109, ROW) && my >= LIST_TOP;
                boolean current = selected == m;
                SkiaFont name = current || m.isEnabled() ? semibold(MODULE) : medium(MODULE);
                if (current && m.isEnabled()) {
                    float span = Math.min(84, name.getStringWidth(names.get(m)));
                    SkiaRender.blurredRoundRect(c, 50, y + 11, span + 10, 8, 4, 12, 0x38FFCF41);
                }
                if (current || hover) SkiaRender.roundRect(c, 43, y + 2, 105, ROW - 4, 3,
                        hover ? 0x0CFFFFFF : 0x20000000);
                int color = m.isEnabled() ? 0xFFFFDF64 : current || hover ? TEXT : 0xFF939691;
                SkiaRender.circle(c, 52, y + ROW / 2, 1.55F, color);
                name.drawStringCenteredY(c, fit(name, names.get(m), 84), 60, y + ROW / 2, color, false);
                if (hover && m.getKey() > 0) hint = names.get(m) + " · " + KeyUtil.getKeyName(m.getKey());
            }
        } finally {
            c.restore();
        }
    }

    private void drawSearch(Canvas c, float mx, float my) {
        boolean hover = inside(mx, my, 420, 10, 74, 16);
        SkiaRender.roundRect(c, 420, 10, 74, 16, 2, hover || focused ? 0x60000000 : FIELD);
        if (focused) SkiaRender.roundRect(c, 424, 25, 66, 0.7F, 0.3F, GOLD);
        SkiaRender.circleOutline(c, 427, 17.3F, 2.1F, 0.85F, TEXT);
        SkiaRender.line(c, 428.7F, 19, 431, 21.3F, 0.85F, TEXT);
        var font = medium(7.3F);
        String label = query.isEmpty() && !focused ? "Search · Ctrl+F" : query;
        while (!label.isEmpty() && font.getStringWidth(label) > 55) label = label.substring(label.offsetByCodePoints(0, 1));
        font.drawStringCenteredY(c, label, 434, 18, TEXT, false);
        if (focused && System.currentTimeMillis() % 1000 < 500)
            SkiaRender.rect(c, 435 + font.getStringWidth(label), 14, 0.7F, 8, GOLD);
    }

    private void drawDetails(Canvas c, float mx, float my) {
        if (selected == null) {
            medium(9).drawStringCenteredY(c, "No modules found", 157, 18, MUTED, false);
            return;
        }
        var title = semibold(TITLE);
        String label = fit(title, names.get(selected), 155);
        title.drawStringCenteredY(c, label, 157, 17.5F, TEXT, false);
        float dx = 163 + title.getStringWidth(label);
        var description = medium(DESCRIPTION);
        description.drawStringCenteredY(c, fit(description, selected.getDescription(), 413 - dx), dx, 19F, SUBTLE, false);
        if (cells.isEmpty()) {
            medium(8).drawStringCenteredY(c, "No additional settings", 164, TOP + 13, SUBTLE, false);
            return;
        }
        c.save();
        try {
            c.clipRect(Rect.makeXYWH(154, TOP, W - 154, H - TOP));
            c.translate(0, -scroll);
            boolean input = my >= TOP && my < H && popup == null;
            for (Section section : sections) {
                float x = section.x, y = section.y;
                if (y - scroll >= H || y + section.height - scroll <= TOP) continue;
                SkiaRender.roundRect(c, x, y, COL, section.height, 3, 0x13000000);
                medium(CAPTION).drawStringCenteredY(c, section.title, x + 9, y + 11, 0xFF8C918B, false);
                boolean hover = input && inside(mx, my + scroll, x + COL - 20, y + 2, 16, 16);
                if (hover) hint = "Undo changes · " + section.title;
                MonolithIcons.reset(c, x + COL - 12, y + 10.5F, hover ? GOLD : 0xA7A5ACA7);
            }
            for (Cell cell : cells) {
                var control = cell.control;
                if (!control.isDragging() && (cell.y - scroll >= H || cell.y + cell.height - scroll < TOP)) continue;
                boolean pointer = input || control.isDragging();
                if (control.getValue() instanceof ModeValue mode) {
                    drawMode(c, mode, cell, pointer && inside(mx, my + scroll, cell.x, cell.y, COL - 8, cell.height));
                } else {
                    control.render(c, pointer ? mx : -1, pointer ? my + scroll : -1, cell.x, cell.y, COL - 8, 1F);
                }
            }
        } finally {
            c.restore();
        }
        if (limit > 0) {
            float track = H - TOP - 7;
            float thumb = Math.max(10, track * track / (track + limit));
            SkiaRender.roundRect(c, W - 4, TOP + (track - thumb) * scroll / limit, 1, thumb, 0.5F, 0x48FFFFFF);
        }
    }

    private void drawMode(Canvas c, ModeValue mode, Cell cell, boolean hover) {
        float cy = cell.y + cell.height / 2;
        var font = semibold(8F);
        var value = medium(7.15F);
        float boxX = cell.x + 81;
        font.drawStringCenteredY(c, fit(font, mode.getName(), 72), cell.x + 5, cy, TEXT, false);
        SkiaRender.roundRect(c, boxX, cy - 7.5F, 74, 15, 2, hover ? 0x55000000 : FIELD);
        String selected = mode.getValue();
        if (mode.getName().equals("Auto Block") && selected.startsWith("Modern Watchdog")) {
            selected = selected.replace("Modern Watchdog", "Modern WD");
        }
        if (mode.getName().equals("Auto Block") && selected.equals("Without NoSlow")) selected = "W/o NoSlow";
        value.drawStringCenteredY(c, fit(value, selected, 54), boxX + 6, cy, TEXT, false);
        SkiaRender.line(c, boxX + 64, cy - 1, boxX + 66, cy + 1, 0.85F, TEXT);
        SkiaRender.line(c, boxX + 66, cy + 1, boxX + 68, cy - 1, 0.85F, TEXT);
        if (hover && value.getStringWidth(mode.getValue()) > 54) hint = mode.getValue();
        else if (hover && font.getStringWidth(mode.getName()) > 72) hint = mode.getName();
    }

    private int visibleOptions() { return Math.min(8, popup.getModes().length); }

    private void drawPopup(Canvas c, float mx, float my) {
        int count = visibleOptions();
        float height = OPTION_HEIGHT * count;
        SkiaRender.blurredRoundRect(c, popupX, popupY + 1, MENU_WIDTH, height, 3, 5, 0x75000000);
        SkiaRender.roundRect(c, popupX, popupY, MENU_WIDTH, height, 3, 0xFF121D18);
        for (int i = 0; i < count; i++) {
            String option = popup.getModes()[firstOption + i];
            float y = popupY + i * OPTION_HEIGHT;
            boolean hover = inside(mx, my, popupX, y, MENU_WIDTH, OPTION_HEIGHT);
            if (hover) SkiaRender.roundRect(c, popupX, y, MENU_WIDTH, OPTION_HEIGHT, 2, 0x17FFFFFF);
            var font = medium(7.6F);
            font.drawStringCenteredY(c, fit(font, option, MENU_WIDTH - 14), popupX + 6, y + OPTION_HEIGHT / 2,
                    popup.is(option) ? MINT : TEXT, false);
        }
        int total = popup.getModes().length;
        if (total > count) SkiaRender.roundRect(c, popupX + MENU_WIDTH - 2, popupY + height * firstOption / total,
                1, height * count / total, 0.5F, 0x87FFFFFF);
    }

    void click(float x, float y, int button) {
        float mx = (x - left) / scale, my = (y - top) / scale;
        if (popup != null) {
            if (button == 0 && inside(mx, my, popupX, popupY, MENU_WIDTH, OPTION_HEIGHT * visibleOptions())) {
                int index = firstOption + (int) ((my - popupY) / OPTION_HEIGHT);
                popup.setValue(popup.getModes()[index]);
            }
            closePopup();
            return;
        }
        if (button == 0 && inside(mx, my, 420, 10, 74, 16)) {
            focusSearch();
            return;
        }
        if (!inside(mx, my, 0, 0, W, H)) return;
        focused = false;
        if (button == 0 && mx < 36) {
            for (int i = 0; i < TABS.length; i++) {
                if (Math.abs(my - tabY(i)) >= 11) continue;
                category = TABS[i];
                focused = false;
                search("");
                return;
            }
            if (Math.abs(my - (H - 45)) < 11) {
                category = Category.Visual;
                all.stream().filter(m -> m.getName().equals("HUD")).findFirst().ifPresent(m -> last.put(category, m));
                focused = false;
                search("");
            }
            return;
        }
        if ((button == 0 || button == 1) && inside(mx, my, 40, LIST_TOP, 109, H - LIST_TOP)) {
            int index = (int) ((my - LIST_TOP + listScroll) / ROW);
            if (index < entries.size()) {
                Module m = entries.get(index);
                select(m);
                if (button == 0) m.toggle();
            }
            return;
        }
        if (my < TOP || mx < 154 || selected == null) return;
        layout();
        float localY = my + scroll;
        for (Section section : sections) {
            if (button == 0 && inside(mx, localY, section.x + COL - 20, section.y + 2, 16, 16)) {
                for (var control : section.controls) {
                    Runnable action = undo.get(control.getValue());
                    if (action != null) action.run();
                    if (control instanceof MonolithRange range && undo.containsKey(range.upper))
                        undo.get(range.upper).run();
                }
                return;
            }
        }
        for (Cell cell : cells) {
            if (!inside(mx, localY, cell.x, cell.y, COL - 8, cell.height)) continue;
            Value value = cell.control.getValue();
            if (value instanceof ModeValue mode && button == 0 && mode.getModes().length > 0) {
                popup = mode;
                popupX = cell.x + COL - 13 - MENU_WIDTH;
                float h = visibleOptions() * OPTION_HEIGHT;
                float below = cell.y - scroll + cell.height;
                popupY = below + h < H - 3 ? below : Math.max(3, cell.y - scroll - h);
                firstOption = Math.clamp(Arrays.asList(mode.getModes()).indexOf(mode.getValue()) - 3,
                        0, mode.getModes().length - visibleOptions());
            } else {
                boolean expandable = value instanceof ColorValue || value instanceof MultiBoolValue;
                int click = expandable && button == 0 && localY < cell.y + 18 ? 1 : button;
                cell.control.mouseClicked(mx, localY, click, cell.x, cell.y, COL - 8);
            }
            return;
        }
    }

    void release(int button) {
        for (var group : groups.values()) for (var control : group) control.mouseReleased(0, 0, button);
    }

    boolean scroll(float x, float y, float delta) {
        float mx = (x - left) / scale, my = (y - top) / scale;
        if (popup != null) {
            firstOption = Math.clamp(firstOption - (int) Math.signum(delta), 0, popup.getModes().length - visibleOptions());
        } else if (inside(mx, my, 36, 0, 117, H)) {
            listScroll = Math.clamp(listScroll - delta * ROW, 0, Math.max(0, entries.size() * ROW - H + LIST_TOP));
        } else if (inside(mx, my, 154, 0, W - 154, H) && cells.stream().noneMatch(cell -> cell.control.isDragging())) {
            scroll = Math.clamp(scroll - delta * 26F, 0, limit);
        }
        return true;
    }

    private static boolean inside(float mx, float my, float x, float y, float width, float height) {
        return mx >= x && mx < x + width && my >= y && my < y + height;
    }
}
