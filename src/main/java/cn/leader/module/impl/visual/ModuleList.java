package cn.leader.module.impl.visual;

import cn.leader.Client;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.ui.hud.ColdMist;
import cn.leader.ui.hud.Drag;
import cn.leader.ui.hud.RaindropListStyle;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.RaindropTheme;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import cn.leader.util.render.VioletTheme;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Path;
import org.jetbrains.skija.RRect;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class ModuleList extends Drag {
    private final ModeValue style = new ModeValue("Style", MonolithTheme.NAME, () -> !TerrainTheme.active(),
            MonolithTheme.NAME, "Classic", "Cold Mist", VioletTheme.NAME);
    private final BoolValue important = new BoolValue("Important", false);
    private final BoolValue suffix = new BoolValue("Suffix", true);
    private final BoolValue lowercase = new BoolValue("Lowercase", false);
    private final BoolValue background = new BoolValue("Background", true);
    private final BoolValue lockPosition = new BoolValue("Lock Position", false);
    private final ModeValue raindropColors = new ModeValue("Raindrop Colors", "Raindrop", RaindropTheme::active,
            "Raindrop", "HUD Theme");
    private final ModeValue bar = new ModeValue("Bar", "Side", () -> !RaindropTheme.active(), "None", "Side", "Glow");
    private final NumberValue fontSize = new NumberValue("Font Size", 9, 7, 12, 0.5F);

    public ModuleList() {
        super("ModuleList");
        setDescription("Module list");
        percentX = 0.998F;
        percentY = 0.01F;
        setMonolithPosition(0.993F, 0.013F);
        setEnabled(true);
    }

    @Override
    public boolean isRightAnchored() {
        return positionX() > 0.5F;
    }

    @Override
    public boolean positionLocked() {
        return lockPosition.getValue();
    }

    @Override
    public void updatePos() {
        var window = mc.getWindow();
        renderX = positionX() * window.getGuiScaledWidth();
        renderY = positionY() * window.getGuiScaledHeight();
    }

    @Override
    protected float movedX(float delta, float widthFraction) {
        float left = Math.clamp(positionX() - (isRightAnchored() ? widthFraction : 0F) + delta, 0F, 1F - widthFraction);
        return left + widthFraction * 0.5F > 0.5F ? left + widthFraction : left;
    }

    private String nameOf(Module module) {
        String name = module.getName();
        return lowercase.getValue() ? name.toLowerCase(java.util.Locale.ROOT) : name;
    }

    private String suffixOf(Module module) {
        if (!suffix.getValue() || module.getSuffix().isEmpty()) return "";
        String text = module.getSuffix();
        return lowercase.getValue() ? text.toLowerCase(java.util.Locale.ROOT) : text;
    }

    @Override
    public void render(Canvas canvas) {
        boolean terrain = TerrainTheme.active();
        boolean raindrop = RaindropTheme.active();
        boolean violet = !terrain && !raindrop && (VioletTheme.hudStyle() || style.is(VioletTheme.NAME));
        boolean monolith = !terrain && !raindrop && !violet && (MonolithTheme.hudStyle() || style.is(MonolithTheme.NAME));
        SkiaFont nameFont = raindrop ? Fonts.bold(fontSize.getValue() * RaindropListStyle.NAME_SCALE)
                : violet ? VioletTheme.font(fontSize.getValue() + 1.5F)
                : monolith ? MonolithTheme.semibold(fontSize.getValue() * 0.75F)
                : Fonts.medium(fontSize.getValue());
        SkiaFont suffixFont = raindrop ? Fonts.semibold(fontSize.getValue() * RaindropListStyle.SUFFIX_SCALE)
                : violet ? VioletTheme.font(fontSize.getValue())
                : monolith ? MonolithTheme.medium(fontSize.getValue() * 0.75F)
                : terrain ? TerrainTheme.mono(fontSize.getValue() - 0.5F) : Fonts.regular(fontSize.getValue());
        boolean shadow = terrain || (!monolith && Fonts.shadow());
        HUD hud = instance.getModuleManager().getModule(HUD.class);
        float rowSpacing = hud == null ? 1.5F : hud.rowSpacing.getValue();

        var visible = Client.instance.getModuleManager().getModuleMap().values().stream()
                .filter(m -> !m.isHidden() && !(m instanceof HUD) && (m.isEnabled() || m.getAnimation().getValue() > 0.02))
                .filter(m -> !important.getValue() || (m.getCategory() != Category.Client && m.getCategory() != Category.Visual));
        if (monolith) {
            renderMonolith(canvas, visible.toList(), nameFont, suffixFont, rowSpacing);
            return;
        }
        if (raindrop) {
            renderRaindrop(canvas, visible.toList(), nameFont, suffixFont, hud);
            return;
        }
        final List<Module> modules = visible
                .sorted(Comparator.comparingDouble((Module m) -> widthOf(m, nameFont, suffixFont)).reversed().thenComparing(Module::getName))
                .toList();

        if (violet) {
            renderViolet(canvas, modules, nameFont, suffixFont);
            return;
        }

        boolean coldMist = !terrain && (ColdMist.hudStyle() || style.is("Cold Mist"));
        float rowHeight = nameFont.getFontHeight() + (coldMist ? 1.5F : terrain ? 2F : 5F);
        float gap = coldMist ? 0 : terrain ? rowSpacing * 0.6F : rowSpacing;
        float radius = Math.min(PanelRenderer.radius(), rowHeight / 2.0F);
        float inset = terrain ? 12F : 10F;
        boolean right = isRightAnchored();
        float textInset = coldMist ? 5F : (!terrain && !bar.is("None") && !right ? 8F : 6F);

        float maxWidth = 0;
        for (Module module : modules) {
            maxWidth = Math.max(maxWidth, widthOf(module, nameFont, suffixFont) + inset);
        }
        this.width = maxWidth;

        boolean compactLayout = gap <= 0.01F;

        float offsetY = renderY;
        float contentBottom = renderY;
        int index = 0;

        for (Module module : modules) {
            module.getAnimation().run(module.isEnabled() ? 1 : 0);
            float progress = (float) module.getAnimation().getValue();
            if (progress <= 0.02F) continue;

            String name = nameOf(module);
            String extra = suffixOf(module);
            float textWidth = widthOf(module, nameFont, suffixFont);
            float boxWidth = textWidth + inset;
            float slide = (1 - progress) * (boxWidth + 12);
            float x = right ? renderX - boxWidth + slide : renderX - slide;
            float y = offsetY;
            if ((coldMist || terrain) && y + rowHeight > screenHeight() - 8) break;
            contentBottom = Math.max(contentBottom, y + rowHeight);
            int color = coldMist ? ColdMist.TEXT : terrain ? TerrainTheme.TEXT : PanelRenderer.accent(index * 2);

            if (background.getValue() && terrain) {
                PanelRenderer.terrainPanel(canvas, x, y, boxWidth, rowHeight, progress);
            } else if (background.getValue() && coldMist) {
                SkiaRender.horizontalGradient(canvas, x, y, boxWidth, rowHeight, 0,
                        SkiaRender.alpha(0x26162234, progress), SkiaRender.alpha(0x75263143, progress));
            } else if (background.getValue()) {
                PanelRenderer.panel(canvas, x, y, boxWidth, rowHeight, radius,
                        progress, color, !compactLayout);
            } else if (!compactLayout && !terrain) {
                SkiaRender.roundRect(canvas, x, y, boxWidth, rowHeight, radius,
                        SkiaRender.alpha(0xFF101014, 0.22F * progress));
            }

            if (!coldMist && !bar.is("None")) {
                float barX = right ? x + boxWidth - (terrain ? 1.7F : 2.5F) : x + 0.5F;
                int marker = terrain ? TerrainTheme.ACCENT : color;
                SkiaRender.roundRect(canvas, barX, y + 3.0F, terrain ? 0.8F : 2.0F, rowHeight - 6.0F,
                        terrain ? 0 : 1.0F, SkiaRender.alpha(marker, progress));
                if (bar.is("Glow")) {
                    SkiaRender.blurredRoundRect(canvas, barX - 1, y + 3.0F, 4.0F, rowHeight - 6.0F, 2.0F, 5.0F,
                            SkiaRender.alpha(marker, progress * 0.7F));
                }
            }

            float textX = x + textInset;
            float centerY = y + rowHeight / 2.0F;
            nameFont.drawStringCenteredY(canvas, name, textX, centerY, SkiaRender.alpha(color, progress), shadow);
            if (!extra.isEmpty()) {
                suffixFont.drawStringCenteredY(canvas, extra, textX + nameFont.getStringWidth(name) + 3.0F, centerY,
                        SkiaRender.alpha(coldMist ? ColdMist.SECONDARY : terrain ? TerrainTheme.MUTED : 0xFFA8A8B3, progress), shadow);
            }

            offsetY += (rowHeight + gap) * progress;
            index++;
        }

        this.height = Math.max(0.0F, contentBottom - renderY);
    }

    private void renderRaindrop(Canvas canvas, List<Module> modules, SkiaFont nameFont, SkiaFont suffixFont, HUD hud) {
        width = height = 0F;
        if (modules.isEmpty()) return;
        boolean right = isRightAnchored();
        float rowHeight = fontSize.getValue() * RaindropListStyle.ROW_SCALE;
        float margin = 3.4F;
        float padding = RaindropListStyle.PADDING;
        float available = screenWidth() - 2F * margin;
        if (available <= padding * 2F) return;

        var skia = Client.instance.getSkiaManager();
        var effects = skia.raindropHudEffects();
        var backdrop = skia.hasFrostedCards() ? skia.backdrop() : null;
        // Measure the displayed strings once, after casing and clipping, then sort by that same width.
        List<RaindropListStyle.Label> labels = new ArrayList<>(modules.size());
        for (Module module : modules) {
            module.getAnimation().run(module.isEnabled() ? 1F : 0F);
            float fade = Math.clamp((float) module.getAnimation().getValue(), 0F, 1F);
            if (fade <= 0.04F) continue;
            labels.add(RaindropListStyle.measure(nameFont, suffixFont, nameOf(module), suffixOf(module), available, fade));
        }
        if (labels.isEmpty()) return;
        labels.sort(RaindropListStyle.BY_WIDTH);
        width = labels.getFirst().width();
        float left = Math.clamp(getLeft(), margin, Math.max(margin, screenWidth() - margin - width));
        renderX = right ? left + width : left;
        renderY = Math.clamp(renderY, margin, Math.max(margin, screenHeight() - rowHeight - margin));

        List<RaindropListStyle.Row> rows = new ArrayList<>(labels.size());
        float y = renderY;
        float phase = RaindropListStyle.phase(System.nanoTime());
        boolean custom = raindropColors.is("HUD Theme");
        for (var label : labels) {
            float rowH = rowHeight * label.opacity();
            if (y + rowH > screenHeight() - margin) break;
            int customColor = custom ? hud.getColor(rows.size() * 2) : 0;
            rows.add(label.place(renderX, y, rowH, right, customColor));
            y += rowH;
        }
        height = y - renderY;
        if (rows.isEmpty()) {
            width = 0F;
            return;
        }
        RaindropListStyle.draw(canvas, rows, nameFont, suffixFont, rowHeight, phase, right, custom,
                background.getValue() ? hud.backgroundAlpha.getValue() : 0F, effects, backdrop);
    }

    private record Line(String name, String suffix, float y, float w, float h, float alpha) {}

    private void renderMonolith(Canvas canvas, List<Module> modules, SkiaFont nameFont, SkiaFont suffixFont, float rowSpacing) {
        boolean right = isRightAnchored();
        float step = fontSize.getValue() + Math.max(1.7F, rowSpacing);
        float padding = 3.3F;
        float margin = 6F;
        float available = screenWidth() - 2 * margin;
        width = height = 0;
        if (available < 10) return;
        List<Line> lines = new ArrayList<>(modules.size());
        renderY = Math.clamp(renderY, margin, Math.max(margin, screenHeight() - step - margin));
        renderX = Math.clamp(renderX, margin, screenWidth() - margin);
        for (var module : modules) {
            module.getAnimation().run(module.isEnabled() ? 1 : 0);
            float fade = Math.clamp((float) module.getAnimation().getValue(), 0F, 1F);
            if (fade <= 0.02F) continue;
            String name = MonolithTheme.displayName(module.getName());
            if (lowercase.getValue()) name = name.toLowerCase(java.util.Locale.ROOT);
            name = MonolithTheme.fit(nameFont, name, available - 2 * padding);
            float nw = nameFont.getStringWidth(name);
            String extra = MonolithTheme.fit(suffixFont, suffixOf(module), available - 2 * padding - nw - 2);
            float w = 2 * padding + nw + (extra.isEmpty() ? 0 : suffixFont.getStringWidth(extra) + 2);
            width = Math.max(width, w);
            lines.add(new Line(name, extra, 0, w, step * fade, fade));
        }
        lines.sort(Comparator.comparingDouble(Line::w).reversed());
        float y = renderY;
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            if (y + line.h > screenHeight() - margin) {
                lines.subList(i, lines.size()).clear();
                break;
            }
            lines.set(i, new Line(line.name, line.suffix, y, line.w, line.h, line.alpha));
            y += line.h;
        }
        if (lines.isEmpty()) return;
        height = y - renderY;
        renderX = right ? Math.max(renderX, margin + width) : Math.min(renderX, screenWidth() - margin - width);
        if (background.getValue()) {
            try (Path shape = new Path()) {
                for (int i = 0; i < lines.size(); i++) {
                    Line line = lines.get(i);
                    float x = right ? renderX - line.w : renderX;
                    float top = i == 0 ? 3.2F : 0;
                    float bottom = i + 1 == lines.size() ? 3.2F : 0;
                    float corner = bottom > 0 ? bottom : Math.clamp(line.w - lines.get(i + 1).w, 0F, 3F);
                    shape.addRRect(RRect.makeXYWH(x, line.y, line.w, line.h, top, top,
                            right ? bottom : corner, right ? corner : bottom));
                }
                PanelRenderer.drawFrostedEffects(canvas, shape, 1F, MonolithTheme.TEAL);
                try (var ink = new org.jetbrains.skija.Paint().setAntiAlias(true).setColor(MonolithTheme.GLASS)) {
                    canvas.drawPath(shape, ink);
                }
            }
        }
        if (bar.is("Glow")) {
            float edge = right ? renderX - 1 : renderX;
            SkiaRender.blurredRoundRect(canvas, edge, renderY, 1, height, 0.5F, 4, 0x8000B1CA);
        }
        for (Line line : lines) {
            float x = (right ? renderX - line.w : renderX) + padding;
            float cy = line.y + line.h * 0.5F;
            int color = SkiaRender.alpha(MonolithTheme.TEAL, line.alpha);
            nameFont.drawStringCenteredY(canvas, line.name, x, cy, color, true);
            if (!line.suffix.isEmpty()) suffixFont.drawStringCenteredY(canvas, line.suffix,
                    x + nameFont.getStringWidth(line.name) + 2, cy, SkiaRender.alpha(0xFFDADBE0, line.alpha), true);
        }
    }

    private void renderViolet(Canvas canvas, List<Module> modules, SkiaFont nameFont, SkiaFont suffixFont) {
        width = 0F;
        height = 0F;
        if (modules.isEmpty()) return;

        float rowHeight = Math.max(18F, nameFont.getFontHeight() + 4F);
        float rowPadding = 15F;
        float screenWidth = mc.getWindow().getGuiScaledWidth();
        float screenHeight = mc.getWindow().getGuiScaledHeight();
        for (Module module : modules) {
            module.getAnimation().run(module.isEnabled() ? 1F : 0F);
            if (module.getAnimation().getValue() <= 0.02F) continue;
            height += rowHeight * (float) module.getAnimation().getValue();
            width = Math.max(width, widthOf(module, nameFont, suffixFont) + rowPadding + 2F);
        }
        width = Math.min(width, screenWidth);
        if (width <= 0F) {
            height = 0F;
            return;
        }

        boolean right = isRightAnchored();
        float left = Math.clamp(getLeft(), 0F, screenWidth - width);
        renderX = right ? left + width : left;
        renderY = Math.clamp(renderY, 0F, Math.max(0F, screenHeight - rowHeight - 4F));
        height = Math.min(height + 4F, screenHeight - renderY);
        if (height < 5F) {
            height = 0F;
            return;
        }
        float y = renderY + 2F;
        float bottom = renderY + height - 2F;
        boolean drawBackground = background.getValue();
        PostProcessing post = getModule(PostProcessing.class);
        if (drawBackground && post != null && (post.shadowActive() || post.glowActive()
                || instance.getSkiaManager().hasFrostedCards())) {
            drawVioletEffects(canvas, modules, nameFont, suffixFont, left, y, bottom, rowHeight, rowPadding, right);
        }
        canvas.save();
        try {
            SkiaRender.clipRoundRect(canvas, left, renderY, width, height, 4.5F);
            for (Module module : modules) {
                float progress = (float) module.getAnimation().getValue();
                if (progress <= 0.02F) continue;
                if (y >= bottom) break;
                float step = rowHeight * progress;
                float naturalWidth = widthOf(module, nameFont, suffixFont) + rowPadding;
                float rowWidth = Math.min(width, naturalWidth);
                float x = right ? left + width - rowWidth : left;
                if (drawBackground) {
                    SkiaRender.roundRect(canvas, x, y, rowWidth, step, right ? 3F : 0F, right ? 0F : 3F,
                            right ? 0F : 3F, right ? 3F : 0F, SkiaRender.alpha(0x7210191D, progress));
                }
                String name = nameOf(module);
                String suffix = suffixOf(module);
                if (rowWidth < naturalWidth) {
                    float textWidth = rowWidth - rowPadding;
                    name = VioletTheme.fit(nameFont, name, textWidth);
                    suffix = VioletTheme.fit(suffixFont, suffix, textWidth - nameFont.getStringWidth(name) - 3F);
                }
                float suffixWidth = suffix.isEmpty() ? 0F : 3F + suffixFont.getStringWidth(suffix);
                float nameWidth = nameFont.getStringWidth(name);
                float textX = right ? x + rowWidth - 8F - nameWidth - suffixWidth : x + 8F;
                float center = y + step / 2F;
                nameFont.drawStringCenteredY(canvas, name, textX, center, SkiaRender.alpha(VioletTheme.TEXT, progress), false);
                if (!suffix.isEmpty()) {
                    suffixFont.drawStringCenteredY(canvas, suffix, textX + nameWidth + 3F, center,
                            SkiaRender.alpha(VioletTheme.MUTED, progress), false);
                }
                y += step;
            }
            if (!bar.is("None")) {
                float marker = right ? left + width - 1.4F : left;
                int accent = VioletTheme.accent(0);
                if (bar.is("Glow")) SkiaRender.blurredRoundRect(canvas, marker - 1F, renderY + 2F, 3F,
                        height - 4F, 1F, 4F, SkiaRender.alpha(accent, 0.55F));
                SkiaRender.rect(canvas, marker, renderY + 2F, 1.4F, height - 4F, accent);
            }
        } finally {
            canvas.restore();
        }
    }

    private void drawVioletEffects(Canvas canvas, List<Module> modules, SkiaFont nameFont, SkiaFont suffixFont,
                                   float left, float y, float bottom, float rowHeight, float rowPadding, boolean right) {
        try (Path shape = new Path()) {
            float alpha = 0F;
            for (Module module : modules) {
                if (y >= bottom) break;
                float progress = (float) module.getAnimation().getValue();
                if (progress <= 0.02F) continue;
                float rowWidth = Math.min(width, widthOf(module, nameFont, suffixFont) + rowPadding);
                float x = right ? left + width - rowWidth : left;
                float step = rowHeight * progress;
                float leadingRadius = right ? 3F : 0F;
                float trailingRadius = right ? 0F : 3F;
                shape.addRRect(RRect.makeXYWH(x, y, rowWidth, Math.min(step, bottom - y),
                        leadingRadius, trailingRadius, trailingRadius, leadingRadius));
                alpha = Math.max(alpha, progress);
                y += step;
            }
            PanelRenderer.drawFrostedEffects(canvas, shape, alpha, VioletTheme.accent(0));
        }
    }

    private float widthOf(Module module, SkiaFont nameFont, SkiaFont suffixFont) {
        String extra = suffixOf(module);
        float width = nameFont.getStringWidth(nameOf(module));
        if (!extra.isEmpty()) width += 6.0F + suffixFont.getStringWidth(extra);
        return width;
    }
}
