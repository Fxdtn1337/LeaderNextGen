package cn.leader.ui.hud;

import cn.leader.ui.font.FontManager;
import cn.leader.ui.font.base.SkiaFont;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.SkiaRender;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.FilterTileMode;
import org.jetbrains.skija.ImageFilter;
import org.jetbrains.skija.Paint;

public final class MonolithWatermark {
    public static final float HEIGHT = 13.5F;
    private static final float BRAND_X = 15.5F;
    private static final String NAME = "Leader";
    private final SkiaFont brand, number;
    private final String fps, ping;
    private final float brandEnd, fpsX, pingX, width;

    public MonolithWatermark(FontManager fonts, String fps, String ping) {
        brand = fonts.get(FontManager.Family.MISANS, FontManager.Weight.BOLD, 6.8F);
        number = fonts.get(FontManager.Family.MISANS, FontManager.Weight.SEMIBOLD, 6.25F);
        this.fps = fps;
        this.ping = ping;
        brandEnd = BRAND_X + brand.getStringWidth(NAME);
        fpsX = brandEnd + (fps.isEmpty() ? 0 : 4.5F);
        pingX = fpsX + number.getStringWidth(fps) + (ping.isEmpty() ? 0 : 4.5F);
        width = pingX + number.getStringWidth(ping) + 5F;
    }

    public float width() { return width; }

    public void draw(Canvas c, float x, float y) {
        float cy = y + HEIGHT / 2;
        SkiaRender.blurredRoundRect(c, x + 2, y, brandEnd + 3, HEIGHT, 5, 14, 0x6800A9C4);
        MonolithTheme.panel(c, x, y, width, HEIGHT, 1F, true);
        // Blur only the emblem and wordmark. Keep the metrics outside the filtered layer.
        try (ImageFilter glow = ImageFilter.makeBlur(2.8F, 2.8F, FilterTileMode.DECAL);
             Paint layer = new Paint().setImageFilter(glow).setAlphaf(0.74F)) {
            c.saveLayer(x - 5, y - 8, x + brandEnd + 10, y + HEIGHT + 8, layer);
            try {
                drawBrand(c, x, cy, 0xFF00BCD4);
            } finally {
                c.restore();
            }
        }
        drawBrand(c, x, cy, MonolithTheme.TEAL);
        number.drawStringCenteredY(c, fps, x + fpsX, cy, MonolithTheme.TEXT, true);
        number.drawStringCenteredY(c, ping, x + pingX, cy, MonolithTheme.TEXT, true);
    }

    private void drawBrand(Canvas c, float x, float cy, int color) {
        MonolithTheme.emblem(c, x + 5.5F, cy - 3F, 6F, color);
        brand.drawStringCenteredY(c, NAME, x + BRAND_X, cy, color, false);
    }
}
