package cn.leader.util.render;

import cn.leader.Client;
import cn.leader.module.impl.client.ClientSetting;
import cn.leader.module.impl.visual.HUD;
import cn.leader.ui.font.FontManager;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.util.IMinecraft;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Paint;
import org.jetbrains.skija.Path;

public final class MonolithTheme {
    public static final String NAME = "Monolith";
    public static final float RADIUS = 4.5F;
    public static final float CONTROL_RADIUS = 3F;
    public static final int SURFACE = 0xD10B101A;
    public static final int SURFACE_ALT = 0xC212202A;
    public static final int HOVER = 0x28FFFFFF;
    public static final int TRACK = 0x44000000;
    public static final int BORDER = 0x25718489;
    public static final int BORDER_STRONG = 0x8B90ADAD;
    public static final int RULE = 0x18FFFFFF;
    public static final int TEXT = 0xFFF9FAFA;
    public static final int MUTED = 0xFFB7BBBB;
    public static final int SUBTLE = 0xFF9DA4A1;
    public static final int ACCENT = 0xFF00B1CA;
    public static final int OUTLINE = 0xFF13F5FF;
    public static final int GLASS = 0x9404070C;
    public static final int TEAL = 0xFF18A9B4;
    public static final int MINT = 0xFF62F88C;
    public static final int LIME = 0xFFE5FF64;
    public static final int GOLD = 0xFFFFD060;
    public static final int ACCENT_SOFT = 0x3800B5CD;
    public static final int ACCENT_DARK = 0xFF0C221C;
    public static final int SUCCESS = 0xFF34D399;
    public static final int WARNING = 0xFFF59E0B;
    public static final int DANGER = 0xFFEF4444;

    public static boolean active() {
        Client client = Client.instance;
        var manager = client == null ? null : client.getModuleManager();
        var settings = manager == null ? null : manager.getModule(ClientSetting.class);
        return settings != null && settings.style.is(NAME);
    }

    public static boolean hudStyle() {
        Client client = Client.instance;
        var manager = client == null ? null : client.getModuleManager();
        var hud = manager == null ? null : manager.getModule(HUD.class);
        return active() || (hud != null && hud.isEnabled() && hud.isMonolith());
    }

    public static float hudScale() {
        return Math.clamp(IMinecraft.mc.getWindow().getGuiScaledHeight() / 470F, 0.62F, 2.5F);
    }

    public enum HealthState {
        AHEAD("W", 0xFF45FF72), EVEN("E", GOLD), BEHIND("L", 0xFFFF526C);

        public final String label;
        public final int color;

        HealthState(String label, int color) {
            this.label = label;
            this.color = color;
        }
    }

    public static HealthState compareHealth(LivingEntity player, LivingEntity target) {
        float lead = player.getHealth() + player.getAbsorptionAmount() - target.getHealth() - target.getAbsorptionAmount();
        return lead > 0.5F ? HealthState.AHEAD : lead < -0.5F ? HealthState.BEHIND : HealthState.EVEN;
    }

    public static SkiaFont regular(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.MISANS, FontManager.Weight.REGULAR, size);
    }

    public static SkiaFont medium(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.MISANS, FontManager.Weight.MEDIUM, size);
    }

    public static SkiaFont semibold(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.MISANS, FontManager.Weight.SEMIBOLD, size);
    }

    public static SkiaFont bold(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.MISANS, FontManager.Weight.BOLD, size);
    }

    public static SkiaFont mono(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.JETBRAINS_MONO, FontManager.Weight.REGULAR, size);
    }

    public static SkiaFont monoBold(float size) {
        return Client.instance.getFontManager().get(FontManager.Family.JETBRAINS_MONO, FontManager.Weight.BOLD, size);
    }

    public static void panel(Canvas canvas, float x, float y, float width, float height, float alpha) {
        panel(canvas, x, y, width, height, alpha, false);
    }

    public static void panel(Canvas canvas, float x, float y, float width, float height, float alpha, boolean lifted) {
        if (width <= 0.5F || height <= 0.5F || alpha <= 0.01F) return;
        float radius = Math.min(RADIUS, Math.min(width, height) * 0.5F);
        PanelRenderer.drawEffects(canvas, x, y, width, height, radius, alpha, TEAL, true);
        SkiaRender.roundRect(canvas, x, y, width, height, radius, SkiaRender.alpha(lifted ? GLASS : 0xA607080D, alpha));
    }

    public static void backdrop(Canvas canvas, float width, float height, float alpha) {
        SkiaRender.verticalGradient(canvas, 0, 0, width, height, 0, SkiaRender.alpha(0xFF202C34, alpha),
                SkiaRender.alpha(0xFF101B20, alpha));
        SkiaRender.horizontalGradient(canvas, 0, 0, width, height, 0, SkiaRender.alpha(0x554F4623, alpha),
                SkiaRender.alpha(0x45377F63, alpha));
    }

    // Applied inside the window clip, after the scene blur and before any text or controls.
    public static void glassTint(Canvas canvas, float w, float h, float alpha, boolean frosted) {
        SkiaRender.rect(canvas, 0, 0, w, h, SkiaRender.alpha(frosted ? 0xAE060B09 : 0xE418201A, alpha));
        SkiaRender.horizontalGradient(canvas, 0, 0, w, h, 0,
                SkiaRender.alpha(0x1852441B, alpha), SkiaRender.alpha(0x18175038, alpha));
        SkiaRender.verticalGradient(canvas, 0, 0, w, h, 0,
                SkiaRender.alpha(0x0C9DBEA3, alpha), SkiaRender.alpha(0x29070200, alpha));

        SkiaRender.horizontalGradient(canvas, 0, 0, w, h, 0,
                SkiaRender.alpha(0x119D6B12, alpha), SkiaRender.alpha(0x141EAD72, alpha));
    }

    public static void sliderLight(Canvas canvas, float x, float y, float width, int color, float alpha) {
        if (width < 1F) return;
        SkiaRender.blurredRoundRect(canvas, x, y, width, 2.5F, 1.25F, 6F,
                SkiaRender.alpha(color, alpha * 0.32F));
    }

    public static void window(Canvas canvas, float w, float h, float alpha) {
        SkiaRender.horizontalGradient(canvas, 0, 0, w, h, 6F,
                SkiaRender.alpha(0xDA22251A, alpha), SkiaRender.alpha(0xDB0F2018, alpha));
        SkiaRender.verticalGradient(canvas, 0, 0, w, h, 6F,
                SkiaRender.alpha(0x0F648758, alpha), SkiaRender.alpha(0x24150702, alpha));
    }

    public static String displayName(String name) {
        return name.replaceAll("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])", " ");
    }

    public static void spectrum(Canvas canvas, float x, float y, float width, float height, float alpha) {
        if (width <= 0F || height <= 0F || alpha <= 0.01F) return;
        SkiaRender.horizontalGradient(canvas, x, y, width, height, Math.min(width, height) * 0.5F,
                SkiaRender.alpha(ACCENT, alpha), SkiaRender.alpha(0xFF48DADB, alpha));
    }

    public static void mark(Canvas canvas, float x, float y, float size, float alpha) {
        emblem(canvas, x, y, size, SkiaRender.alpha(ACCENT, alpha));
    }

    public static void emblem(Canvas canvas, float x, float y, float size, int color) {
        canvas.save();
        try (Path shape = new Path(); Paint paint = new Paint().setAntiAlias(true).setColor(color)) {
            canvas.translate(x, y);
            canvas.scale(size / 20F, size / 20F);
            shape.moveTo(2, 2).lineTo(7, 1).lineTo(18, 6).lineTo(13, 9).closePath();
            shape.moveTo(2, 5).lineTo(7, 8).lineTo(7, 17).lineTo(2, 20).closePath();
            shape.moveTo(9, 13).lineTo(19, 8).lineTo(19, 13).lineTo(9, 18).closePath();
            canvas.drawPath(shape, paint);
        } finally {
            canvas.restore();
        }
    }

    public static String fit(SkiaFont font, String text, float maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0F) return "";
        if (font.getStringWidth(text) <= maxWidth) return text;
        if (font.getStringWidth("…") > maxWidth) return "";
        String trimmed = text;
        while (!trimmed.isEmpty() && font.getStringWidth(trimmed + "…") > maxWidth) {
            trimmed = trimmed.substring(0, trimmed.offsetByCodePoints(trimmed.length(), -1));
        }
        return trimmed.isEmpty() ? "…" : trimmed + "…";
    }

    private MonolithTheme() {
    }
}
