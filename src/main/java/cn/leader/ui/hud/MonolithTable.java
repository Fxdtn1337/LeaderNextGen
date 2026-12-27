package cn.leader.ui.hud;

import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.SkiaRender;
import org.jetbrains.skija.Canvas;

import java.util.List;

public final class MonolithTable {
    public enum Icon { KEYBOARD, FLASK, BARS }
    public record Row(String name, String value, int color) {}

    public static void draw(Drag drag, Canvas c, Icon icon, String title, List<Row> rows,
                            boolean header, boolean background) {
        var font = MonolithTheme.semibold(6.35F);
        float padding = 5.4F;
        float label = 0F, value = 0F;
        for (var row : rows) {
            label = Math.max(label, font.getStringWidth(row.name));
            value = Math.max(value, font.getStringWidth(row.value));
        }
        drag.width = Math.min(drag.screenWidth(), Math.max(77F, label + value + 2 * padding + 9F));
        float top = header ? 13.5F : 3F;
        int visible = Math.min(rows.size(), Math.max(0, (int) ((drag.screenHeight() - top - 3F) / 10F)));
        drag.height = top + visible * 10F + 3F;
        drag.fitToScreen();
        float x = drag.getLeft(), y = drag.getTop();
        if (background) MonolithTheme.panel(c, x, y, drag.width, drag.height, 1F, true);
        if (header) {
            SkiaRender.blurredRoundRect(c, x + 3, y + 2, 39, 8, 4, 9, 0x6700AEBF);
            drawIcon(c, icon, x + padding, y + 6.8F);
            MonolithTheme.semibold(6.75F).drawStringCenteredY(c, title, x + padding + 10F,
                    y + 6.8F, MonolithTheme.TEAL, false);
        }
        for (int i = 0; i < visible; i++) {
            var row = rows.get(i);
            float cy = y + top + i * 10F + 5F;
            float right = x + drag.width - padding;
            String name = MonolithTheme.fit(font, row.name, drag.width - 2 * padding - value - 4F);
            font.drawStringCenteredY(c, name, x + padding, cy, row.color, true);
            font.drawStringCenteredY(c, row.value, right - font.getStringWidth(row.value), cy, row.color, true);
        }
    }

    private static void drawIcon(Canvas c, Icon icon, float x, float cy) {
        int color = MonolithTheme.TEAL;
        switch (icon) {
            case KEYBOARD -> {
                SkiaRender.roundRectOutline(c, x + 0.4F, cy - 1.75F, 6F, 3.5F, 0.5F, 0.75F, color);
                for (int i = 0; i < 4; i++) SkiaRender.rect(c, x + 1.3F + i * 1.2F, cy - 1F, 0.7F, 0.7F, color);
                SkiaRender.rect(c, x + 1.8F, cy + 0.3F, 3.2F, 0.65F, color);
            }
            case FLASK -> {
                SkiaRender.roundRect(c, x + 2, cy - 3.5F, 3, 1.25F, 0.4F, color);
                SkiaRender.line(c, x + 2.7F, cy - 2.5F, x + 2.7F, cy - 1, 0.75F, color);
                SkiaRender.line(c, x + 4.3F, cy - 2.5F, x + 4.3F, cy - 1, 0.75F, color);
                SkiaRender.roundRectOutline(c, x + 1.4F, cy - 1, 4.2F, 3.9F, 1.7F, 0.8F, color);
                SkiaRender.roundRect(c, x + 1.5F, cy + 0.9F, 4, 1.9F, 0.8F, color);
            }
            case BARS -> {
                for (int i = 0; i < 3; i++) SkiaRender.roundRect(c, x + 2.2F * i, cy - i * 1.5F,
                        1.4F, 2.5F + i * 1.5F, 0.5F, color);
            }
        }
    }

    private MonolithTable() {}
}
