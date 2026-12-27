package cn.leader.module.impl.visual;

import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.ui.hud.ColdMist;
import cn.leader.ui.hud.RaindropGlass;
import cn.leader.ui.hud.Drag;
import cn.leader.ui.hud.MonolithTable;
import cn.leader.ui.hud.EffectTimer;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.RaindropTheme;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import cn.leader.util.render.VioletTheme;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import org.jetbrains.skija.Canvas;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;

public final class PotionHUD extends Drag {
    private final ModeValue style = new ModeValue("Style", MonolithTheme.NAME, () -> !TerrainTheme.active(),
            MonolithTheme.NAME, "Classic", VioletTheme.NAME);
    private final BoolValue background = new BoolValue("Background", true);
    private final BoolValue header = new BoolValue("Header", true);
    private final IdentityHashMap<MobEffectInstance, EffectTimer> timers = new IdentityHashMap<>();

    public PotionHUD() {
        super("PotionHUD");
        setDescription("Active potion effects");
        percentX = 0.01F;
        percentY = 0.28F;
        setMonolithPosition(0.007F, 0.473F);
        setEnabled(true);
    }

    // Update even when the HUD is hidden, so opening a menu does not restart the rings.
    public void tickTimers() {
        if (mc.player == null) {
            timers.clear();
            return;
        }
        if (timers.isEmpty() && mc.player.getActiveEffects().isEmpty()) return;
        timers.keySet().removeIf(effect -> mc.player.getEffect(effect.getEffect()) != effect);
        for (var effect : mc.player.getActiveEffects()) progress(effect);
    }

    private float progress(MobEffectInstance effect) {
        return timers.computeIfAbsent(effect, ignored -> new EffectTimer())
                .remaining(effect.getDuration(), effect.getAmplifier());
    }

    @Override
    public void render(Canvas canvas) {
        if (mc.player == null) {
            this.width = 0;
            this.height = 0;
            return;
        }

        boolean raindrop = RaindropTheme.active();
        List<Row> rows = new ArrayList<>();
        for (MobEffectInstance effect : mc.player.getActiveEffects()) {
            String name = effect.getEffect().value().getDisplayName().getString();
            if (effect.getAmplifier() > 0) {
                name += " " + roman(effect.getAmplifier() + 1);
            }
            int color = 0xFF000000 | effect.getEffect().value().getColor();
            if (raindrop && effect.getEffect().equals(MobEffects.SPEED)) color = RaindropGlass.CYAN;
            rows.add(new Row(name, raindrop ? "" : formatDuration(effect), color, raindrop ? progress(effect) : 1F));
        }

        if (rows.isEmpty() && mc.gui.screen() instanceof ChatScreen) {
            if (raindrop) rows.add(new Row("Speed", "", RaindropGlass.CYAN, 0.75F));
            else {
                rows.add(new Row("Speed II", "01:45", 0xFF7CAFC6, 1F));
                rows.add(new Row("Strength", "00:52", 0xFF932423, 1F));
            }
        }

        if (rows.isEmpty()) {
            this.width = 0;
            this.height = 0;
            return;
        }

        rows.sort(Comparator.comparing(Row::name));
        if (raindrop) {
            var font = Fonts.medium(5.8F);
            width = 0;
            for (Row row : rows) width = Math.max(width, 29F + font.getStringWidth(row.name()));
            height = 24F * rows.size() + 2F * (rows.size() - 1);
            fitToScreen();
            float top = renderY;
            for (Row row : rows) {
                if (background.getValue()) ColdMist.panel(canvas, renderX, top, width, 24F, 1F);
                RaindropGlass.ring(canvas, renderX + 11F, top + 12F, 5.1F, row.color(),
                        instance.getSkiaManager().raindropHudEffects(), row.remaining());
                font.drawStringCenteredY(canvas, row.name(), renderX + 21F, top + 12F, RaindropGlass.TEXT, true);
                top += 26F;
            }
            return;
        }

        boolean terrain = TerrainTheme.active();
        boolean violet = !terrain && (VioletTheme.hudStyle() || style.is(VioletTheme.NAME));
        boolean monolith = !terrain && !violet && (MonolithTheme.hudStyle() || style.is(MonolithTheme.NAME));
        if (monolith) {
            var entries = rows.stream().map(row -> new MonolithTable.Row(row.name(),
                    row.duration().startsWith("0") ? row.duration().substring(1) : row.duration(), MonolithTheme.TEXT)).toList();
            MonolithTable.draw(this, canvas, MonolithTable.Icon.FLASK, "Potions", entries,
                    header.getValue(), background.getValue());
            return;
        }
        SkiaFont nameFont = violet ? VioletTheme.font(8F)
                : Fonts.regular(terrain ? 7.5F : 8.5F);
        SkiaFont timeFont = violet ? VioletTheme.font(8F)
                : terrain ? TerrainTheme.mono(7.5F) : Fonts.number(8.5F);
        boolean shadow = terrain || Fonts.shadow();

        float padding = terrain ? 4F : violet ? 6F : 7F;
        float rowHeight = terrain ? 11F : violet ? 13F : 15F;
        boolean drawHeader = header.getValue();
        float headerHeight = drawHeader ? (terrain ? 11F : violet ? 14F : 17F) : 0F;
        float marker = 10.0F;

        float nameWidth = 0;
        float timeWidth = 0;
        for (Row row : rows) {
            nameWidth = Math.max(nameWidth, nameFont.getStringWidth(row.name()));
            timeWidth = Math.max(timeWidth, timeFont.getStringWidth(row.duration()));
        }

        this.width = Math.max(terrain ? 82F : 96F, padding * 2 + marker + nameWidth + (terrain ? 9F : 12F) + timeWidth);
        this.height = padding * 2 + headerHeight + rowHeight * rows.size();
        if (violet) fitToScreen();

        if (background.getValue()) {
            if (terrain) PanelRenderer.terrainPanel(canvas, renderX, renderY, width, height, 1F);
            else if (violet) VioletTheme.panel(canvas, renderX, renderY, width, height, 1F);
            else PanelRenderer.panel(canvas, renderX, renderY, width, height);
        }

        if (drawHeader) {
            float headerTop = renderY + padding;
            float headerCenter = headerTop + headerHeight / 2.0F;
            SkiaFont heading = violet ? VioletTheme.semibold(8F) : Fonts.semibold(terrain ? 7F : 8F);
            heading.drawStringCenteredY(canvas, terrain ? "效果" : violet ? "Effects" : "EFFECTS", renderX + padding, headerCenter,
                    terrain ? TerrainTheme.ACCENT : violet ? VioletTheme.TEXT : PanelRenderer.accent(0), shadow);
            SkiaRender.line(canvas, renderX + padding, headerTop + headerHeight - 1.0F, renderX + this.width - padding,
                    headerTop + headerHeight - 1.0F, 0.5F, terrain ? TerrainTheme.RULE : 0x24FFFFFF);
        }

        float y = renderY + padding + headerHeight;
        for (Row row : rows) {
            float centerY = y + rowHeight / 2.0F;
            SkiaRender.circle(canvas, renderX + padding + 3.0F, centerY, 2.5F, row.color());
            nameFont.drawStringCenteredY(canvas, row.name(), renderX + padding + marker, centerY,
                    terrain ? TerrainTheme.TEXT : violet ? VioletTheme.TEXT : 0xFFEFEFF2, shadow);
            timeFont.drawStringCenteredY(canvas, row.duration(),
                    renderX + width - padding - timeFont.getStringWidth(row.duration()), centerY,
                    terrain ? TerrainTheme.MUTED : violet ? VioletTheme.MUTED : 0xFFB5B5BE, shadow);
            y += rowHeight;
        }
    }

    private static String formatDuration(MobEffectInstance effect) {
        if (effect.isInfiniteDuration()) return "∞";
        int seconds = Math.max(0, effect.getDuration() / 20);
        int minutes = seconds / 60;
        return String.format(java.util.Locale.ROOT, "%02d:%02d", minutes, seconds % 60);
    }

    private static String roman(int value) {
        return switch (value) {
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> String.valueOf(value);
        };
    }

    private record Row(String name, String duration, int color, float remaining) {
    }
}
