package cn.leader.ui.clickgui;

import cn.leader.module.Category;
import cn.leader.module.impl.visual.PostProcessing;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.util.IMinecraft;
import cn.leader.util.animation.Easing;
import cn.leader.util.animation.EasingAnimation;
import cn.leader.util.misc.MouseUtil;
import cn.leader.util.render.AuroraTheme;
import cn.leader.util.render.DragonTheme;
import cn.leader.util.render.Fonts;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.PanelRenderer;
import cn.leader.util.render.Atmosphere;
import cn.leader.util.render.SkiaRender;
import cn.leader.util.render.TerrainTheme;
import cn.leader.util.render.VioletTheme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.ClipMode;
import org.jetbrains.skija.Rect;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class ClickGUIScreen extends Screen implements IMinecraft {
    private final List<Panel> panels = new ArrayList<>();
    private final TerrainClickGUI terrain;
    private final MonolithClickGUI editor;
    private final EasingAnimation openAnimation = new EasingAnimation(Easing.EASE_OUT_QUART, 250);
    private float scrollOffset;
    private float contentBottom;
    private boolean searching;
    private String query = "";
    private final float[] columnHeights = new float[Category.values().length];

    public ClickGUIScreen() {
        super(Component.literal("ClickGUI"));
        editor = new MonolithClickGUI(instance.getModuleManager().getModuleMap().values());
        terrain = new TerrainClickGUI(instance.getModuleManager().getModuleMap().values());
        for (Category category : Category.values()) {
            panels.add(new Panel(category, 136, 62));
        }
    }

    @Override
    protected void init() {
        openAnimation.setValue(0);
        openAnimation.run(1);
    }

    private float mouseX() {
        return (float) mc.mouseHandler.getScaledXPos(mc.getWindow());
    }

    private float mouseY() {
        return (float) mc.mouseHandler.getScaledYPos(mc.getWindow());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    }

    public void renderSkia(Canvas canvas) {
        SkiaFont.drawWithOutlines(canvas, () -> drawScreen(canvas));
    }

    private void drawScreen(Canvas canvas) {
        openAnimation.run(1);
        float progress = (float) openAnimation.getValue();
        if (progress <= 0.01F) return;
        float width = mc.getWindow().getGuiScaledWidth();
        float height = mc.getWindow().getGuiScaledHeight();
        if (TerrainTheme.active()) {
            terrain.render(canvas, terrainLayout(), width, height, mouseX(), mouseY(), progress);
            return;
        }

        if (MonolithTheme.active()) {
            PostProcessing post = instance.getModuleManager().getModule(PostProcessing.class);
            var manager = instance.getSkiaManager();
            if (post != null && post.blurActive()) {
                // The backdrop samples physical pixels, independent of Minecraft GUI scale.
                float sigma = Math.clamp(manager.skia.getHeight() / 36F, 15F, 42F)
                        * post.blurRadius.getValue() / 12F;
                manager.backdrop().capture(manager.skia, post.downsample(), sigma);
            }
            editor.render(canvas, width, height, mouseX(), mouseY(), progress, post, manager.backdrop().isReady());
            return;
        }
        boolean violet = VioletTheme.active();
        float scale = violet ? violetScale() : 1F;
        canvas.save();
        try {
            canvas.scale(scale, scale);
            drawPanels(canvas, width / scale, height / scale, mouseX() / scale, mouseY() / scale, progress, violet);
        } finally {
            canvas.restore();
        }
    }

    private void drawPanels(Canvas canvas, float width, float height, float mouseX, float mouseY,
                            float progress, boolean violet) {
        PostProcessing post = instance.getModuleManager().getModule(PostProcessing.class);
        boolean dim = post == null || (post.isEnabled() && post.screenDim.getValue());
        if (violet) {
            if (dim) SkiaRender.rect(canvas, 0, 0, width, height, SkiaRender.alpha(VioletTheme.BACKGROUND, progress));
        } else if (AuroraTheme.active()) {
            AuroraTheme.drawScene(canvas, width, height, 0F, 0F, AuroraTheme.time());
            if (dim) {
                SkiaRender.rect(canvas, 0, 0, width, height, SkiaRender.alpha(AuroraTheme.INK, 0.30F * progress));
            }
        } else {
            SkiaRender.verticalGradient(canvas, 0, 0, width, height, 0,
                    SkiaRender.alpha(Atmosphere.active() ? 0xBA4A607B : 0xFF0B0B12, 0.94F * progress),
                    SkiaRender.alpha(Atmosphere.active() ? 0xDB17233A : 0xFF171421, 0.94F * progress));
            if (dim) {
                SkiaRender.rect(canvas, 0, 0, width, height, SkiaRender.alpha(0x48000000, progress));
            }
        }
        instance.getSkiaManager().captureBackdrop(post);

        layoutPanels(width, height, violet);
        float offsetY = contentOffset(violet);
        float contentMouseY = mouseY - offsetY;
        float viewTop = 0F;
        float contentMouseX = mouseY < viewTop ? -1F : mouseX;

        canvas.save();
        canvas.clipRect(Rect.makeXYWH(0, viewTop, width, Math.max(0F, height - viewTop)), ClipMode.INTERSECT, true);
        canvas.translate(0, offsetY);
        Panel hoveredPanel = null;
        for (Panel panel : panels) {
            if (violet && !panel.hasRows()) continue;
            panel.render(canvas, mouseX, contentMouseY, progress, viewTop - offsetY, height - offsetY,
                    contentMouseX >= 0F);
            if (panel.isHovered(contentMouseX, contentMouseY)) hoveredPanel = panel;
        }
        canvas.restore();

        if (violet) drawVioletTools(canvas, width, height, mouseX, mouseY, progress);
        else if (!Atmosphere.active() && !AuroraTheme.active()) renderPortrait(canvas, width, height, progress);

        String description = hoveredPanel == null ? null : hoveredPanel.hoveredDescription(mouseX, contentMouseY);
        if (description != null && !description.isEmpty() && progress > 0.9F) {
            SkiaFont font = Fonts.regular(8);
            description = VioletTheme.fit(font, description, width - 14);
            float w = font.getStringWidth(description) + 12F;
            float x = Math.min(mouseX + 8, width - w - 2);
            float y = Math.min(mouseY + 8, height - 15);
            PanelRenderer.panel(canvas, x, y, w, 13, 4, 1.0F, 0, false);
            font.drawStringCenteredY(canvas, description, x + 5, y + 6.5F, 0xFFE4E4EA, false);
        }
    }

    private void layoutPanels(float width, float height, boolean violet) {
        boolean aurora = AuroraTheme.active();
        float portraitSpace = !violet && !aurora && width >= 300F && !Atmosphere.active() ? 154F : 0F;
        float gridLeft = violet ? Math.min(20F, width * 0.04F) : aurora ? 18F : 14F;
        float gridTop = violet ? Math.min(36F, height * 0.075F) : aurora ? 24F : 16F;
        float gridGap = violet ? 8F : 10F;
        float availableWidth = violet ? Math.max(1F, width - gridLeft - 45F) : width - portraitSpace - 24F;
        float panelWidth = violet ? Math.min(Panel.VIOLET_WIDTH, availableWidth) : Panel.WIDTH;
        int gridColumns = Math.clamp((int) ((availableWidth + gridGap) / (panelWidth + gridGap)), 1, columnHeights.length);
        float bodyLimit = violet ? Math.max(36F, height - gridTop - 59F) : Float.POSITIVE_INFINITY;
        Arrays.fill(columnHeights, 0.0F);
        int index = 0;
        for (Panel panel : panels) {
            if (violet && !panel.hasRows()) continue;
            int column = index++ % gridColumns;
            float panelY = gridTop + columnHeights[column];
            float panelX = gridLeft + column * (panelWidth + gridGap);
            panel.setPosition(panelX, panelY, panelWidth);
            panel.setDraggable(false);
            columnHeights[column] += panel.measureFullHeight(bodyLimit) + gridGap;
        }
        contentBottom = 0F;
        for (float columnHeight : columnHeights) contentBottom = Math.max(contentBottom, gridTop + columnHeight - gridGap);
        scrollOffset = Math.clamp(scrollOffset, minScroll(height), 0F);
    }

    private float minScroll(float height) {
        return Math.min(0F, height - contentBottom - 12F);
    }

    private float contentOffset(boolean violet) {
        return scrollOffset + (violet ? 0F : (1F - (float) openAnimation.getValue()) * 20F);
    }

    private static float violetScale() {
        var window = mc.getWindow();
        float maxScale = Math.max(2F, window.getWidth() / 960F);
        return Math.min(1F, maxScale / window.getGuiScale());
    }

    private void drawVioletTools(Canvas canvas, float width, float height, float mouseX, float mouseY, float alpha) {
        float x = width - 26F;
        float searchY = height / 2F - 17F;
        float closeY = height / 2F + 21F;
        boolean overSearch = toolHovered(mouseX, mouseY, x, searchY);
        boolean overClose = toolHovered(mouseX, mouseY, x, closeY);
        if (searching || overSearch) {
            SkiaRender.roundRect(canvas, x - 11F, searchY - 11F, 22F, 22F, 5F,
                    SkiaRender.alpha(VioletTheme.HOVER, alpha));
        }
        if (overClose) {
            SkiaRender.roundRect(canvas, x - 11F, closeY - 11F, 22F, 22F, 5F,
                    SkiaRender.alpha(VioletTheme.HOVER, alpha));
        }
        VioletIcons.search(canvas, x, searchY, SkiaRender.alpha(VioletTheme.TEXT, alpha));
        VioletIcons.close(canvas, x, closeY, SkiaRender.alpha(VioletTheme.TEXT, alpha));
        if (searching) {
            float fieldWidth = searchFieldWidth(x);
            float fieldX = x - fieldWidth - 14F;
            SkiaRender.roundRect(canvas, fieldX, searchY - 10F, fieldWidth, 20F, 4F, VioletTheme.HOVER);
            SkiaRender.roundRectOutline(canvas, fieldX, searchY - 10F, fieldWidth, 20F, 4F, 0.7F, VioletTheme.accent(0));
            SkiaFont font = VioletTheme.font(8.5F);
            String label = query.isEmpty() ? "Search modules" : query;
            font.drawStringCenteredY(canvas, VioletTheme.fit(font, label, fieldWidth - 12F),
                    fieldX + 6F, searchY, query.isEmpty() ? VioletTheme.MUTED : VioletTheme.TEXT, false);
            if (panels.stream().noneMatch(Panel::hasRows)) {
                font.drawStringCenteredY(canvas, "No modules found", 20F, 50F, VioletTheme.MUTED, false);
            }
        }
    }

    private static boolean toolHovered(float mouseX, float mouseY, float x, float y) {
        return MouseUtil.isHovered(mouseX, mouseY, x - 11F, y - 11F, 22F, 22F);
    }

    private static float searchFieldWidth(float toolX) {
        return Math.min(136F, toolX - 22F);
    }

    private void updateQuery(String value) {
        query = value;
        if (MonolithTheme.active()) {
            editor.search(value);
            return;
        }
        String normalized = value.strip().toLowerCase(Locale.ROOT);
        for (Panel panel : panels) panel.setSearchQuery(normalized);
        scrollOffset = 0F;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (!(VioletTheme.active() || MonolithTheme.active()) || !searching) return super.charTyped(event);
        if (event.isAllowedChatCharacter() && query.length() < 80) updateQuery(query + event.codepointAsString());
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_P && (event.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0) {
            mc.setScreenAndShow(new ConfigScreen(this));
            return true;
        }
        if (MonolithTheme.active() && event.key() == GLFW.GLFW_KEY_ESCAPE && editor.closePopup()) return true;
        if (MonolithTheme.active() && event.key() == GLFW.GLFW_KEY_ESCAPE && !searching && !query.isEmpty()) {
            updateQuery("");
            return true;
        }
        if (!(VioletTheme.active() || MonolithTheme.active())) return super.keyPressed(event);
        if (event.key() == GLFW.GLFW_KEY_F && (event.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0) {
            searching = true;
            if (MonolithTheme.active()) editor.focusSearch();
            return true;
        }
        if (!searching) return super.keyPressed(event);
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
            searching = false;
            editor.blurSearch();
            updateQuery("");
        } else if (event.key() == GLFW.GLFW_KEY_BACKSPACE && !query.isEmpty()) {
            updateQuery(query.substring(0, query.offsetByCodePoints(query.length(), -1)));
        }
        return true;
    }

    private void renderPortrait(Canvas canvas, float width, float height, float alpha) {
        float portraitWidth = 145;
        float portraitHeight = 226;
        float x = Math.max(8.0F, width - portraitWidth - 10.0F);
        float y = Math.max(8.0F, height - portraitHeight - 10.0F);

        DragonTheme.drawPortrait(canvas, x, y, portraitWidth, portraitHeight, alpha);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (TerrainTheme.active()) {
            boolean handled = terrain.mouseClicked(terrainLayout(), (float) event.x(), (float) event.y(),
                    event.button(), this::onClose);
            if (!TerrainTheme.active()) instance.getConfigManager().saveAll();
            return handled || super.mouseClicked(event, doubleClick);
        }
        boolean violet = VioletTheme.active();
        float scale = violet ? violetScale() : 1F;
        float mouseX = (float) event.x() / scale;
        float screenY = (float) event.y() / scale;
        int button = event.button();
        if (MonolithTheme.active()) {
            editor.click(mouseX, screenY, button);
            searching = editor.searching();
            query = editor.query();
            if (!MonolithTheme.active()) {
                editor.dismiss();
                searching = false;
                updateQuery("");
                instance.getConfigManager().saveAll();
            }
            return true;
        }
        if (violet) {
            float x = mc.getWindow().getGuiScaledWidth() / scale - 26F;
            float center = mc.getWindow().getGuiScaledHeight() / scale / 2F;
            float searchY = center - 17F;
            if (toolHovered(mouseX, screenY, x, center + 21F)) {
                if (button == 0) onClose();
                return true;
            }
            if (toolHovered(mouseX, screenY, x, searchY)) {
                if (button == 0) {
                    searching = !searching;
                    if (!searching) updateQuery("");
                }
                return true;
            }
            float fieldWidth = searchFieldWidth(x);
            if (searching && MouseUtil.isHovered(mouseX, screenY, x - fieldWidth - 14F,
                    searchY - 10F, fieldWidth, 20F)) {
                return true;
            }
        }
        float mouseY = screenY - contentOffset(violet);
        boolean handled = false;
        for (int i = panels.size() - 1; i >= 0; i--) {
            if (violet && !panels.get(i).hasRows()) continue;
            if (panels.get(i).mouseClicked(mouseX, mouseY, button)) {
                handled = true;
                break;
            }
        }

        if (violet != VioletTheme.active() || MonolithTheme.active()) {
            searching = false;
            updateQuery("");
            instance.getConfigManager().saveAll();
        } else if (TerrainTheme.active()) {
            instance.getConfigManager().saveAll();
        }
        return handled || super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        boolean violet = VioletTheme.active();
        float scale = violet ? violetScale() : 1F;
        float mouseX = (float) event.x() / scale;
        float mouseY = (float) event.y() / scale - contentOffset(violet);
        int button = event.button();
        editor.release(button);
        var layout = terrainLayout();
        terrain.mouseReleased(layout.mouseX(mouseX), layout.mouseY((float) event.y()), button);
        for (Panel panel : panels) {
            panel.mouseReleased(mouseX, mouseY, button);
        }

        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (TerrainTheme.active()) return terrain.mouseScrolled(terrainLayout(), mouseX, mouseY, scrollY);
        float viewHeight = mc.getWindow().getGuiScaledHeight();
        boolean violet = VioletTheme.active();
        if (MonolithTheme.active()) return editor.scroll((float) mouseX, (float) mouseY, (float) scrollY);
        if (violet) {
            float scale = violet ? violetScale() : 1F;
            float localX = (float) mouseX / scale;
            float localY = (float) mouseY / scale - contentOffset(violet);
            viewHeight /= scale;
            for (Panel panel : panels) {
                if (panel.hasRows() && panel.scrollBody(localX, localY, (float) scrollY, false)) return true;
            }
        }
        scrollOffset = Math.clamp(scrollOffset + (float) scrollY * 28F, minScroll(viewHeight), 0F);
        return true;
    }

    private TerrainClickGUI.Layout terrainLayout() {
        return TerrainClickGUI.Layout.create(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }

    @Override
    public void removed() {
        editor.dismiss();
        terrain.mouseReleased(0, 0, 0);
        for (Panel panel : panels) panel.mouseReleased(0, 0, 0);
        searching = false;
        if (!query.isEmpty()) updateQuery("");
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
