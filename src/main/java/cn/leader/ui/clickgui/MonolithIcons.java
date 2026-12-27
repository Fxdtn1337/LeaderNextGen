package cn.leader.ui.clickgui;

import cn.leader.module.Category;
import cn.leader.util.render.SkiaRender;
import org.jetbrains.skija.Canvas;
import org.jetbrains.skija.Paint;
import org.jetbrains.skija.Path;

final class MonolithIcons {
    private MonolithIcons() {}

    static void draw(Canvas c, Category category, float x, float y, int color) {
        c.save();
        c.translate(x, y);
        try (Path p = new Path(); Paint ink = new Paint().setAntiAlias(true).setColor(color)) {
            switch (category) {
                case Combat -> p.moveTo(0, -5).lineTo(4,-3.5F).lineTo(4,0)
                        .quadTo(4,3,0,5).quadTo(-4,3,-4,0).lineTo(-4,-3.5F).closePath();
                case Movement -> {
                    p.moveTo(-5,-2).lineTo(-2,-5).lineTo(0,-1).lineTo(4,1)
                            .quadTo(6,2,5,4).lineTo(0,4).closePath();
                    SkiaRender.line(c,-5,1,-3,1,0.8F,color);
                    SkiaRender.line(c,-4,3,-2,3,0.8F,color);
                }
                case Player -> {
                    SkiaRender.circle(c,0,-2.8F,2.3F,color);
                    SkiaRender.roundRect(c,-4.5F,0.7F,9,4,2,color);
                }
                case Visual -> {
                    p.moveTo(-5,0).quadTo(0,-7.5F,5,0).quadTo(0,7.5F,-5,0).closePath();
                    c.drawPath(p, ink);
                    SkiaRender.circle(c,0,0,2.4F,0xFF20291C);
                    SkiaRender.circle(c,0,0,1.2F,color);
                    return;
                }
                case Misc -> {
                    for (int i = 0; i < 4; i++)
                        SkiaRender.roundRect(c, -4.5F + (i % 2) * 5, -4.5F + (i / 2) * 5, 4, 4, 1,color);
                }
                case Client -> {
                    p.moveTo(-3.7F,-5).lineTo(1,-5).lineTo(3.7F,-2.3F)
                            .lineTo(3.7F,5).lineTo(-3.7F,5).closePath();
                    c.drawPath(p, ink);
                    SkiaRender.line(c,-2,-1,0,-1,0.8F,0xFF20291C);
                    SkiaRender.line(c,-2,1.4F,2,1.4F,0.8F,0xFF20291C);
                    return;
                }
            }
            if (!p.isEmpty()) c.drawPath(p, ink);
        } finally {
            c.restore();
        }
    }

    static void palette(Canvas c, float x, float y, int color) {
        SkiaRender.circle(c, x, y, 4.7F, color);
        SkiaRender.circle(c, x + 2, y + 2.2F, 1.9F, 0xFF20291C);
        for (int i = 0; i < 4; i++)
            SkiaRender.circle(c, x - 2.8F + i * 1.85F, y - (i == 1 || i == 2 ? 2.4F : 0.5F), 0.7F, 0xFF20291C);
    }

    static void reset(Canvas c, float x, float y, int color) {
        float px = x + 3, py = y + 0.7F;
        for (int i = 1; i <= 14; i++) {
            double angle = 0.23 + i * 0.378;
            float nx = x + 3 * (float) Math.cos(angle), ny = y + 3 * (float) Math.sin(angle);
            SkiaRender.line(c, px, py, nx, ny, 0.9F, color);
            px = nx;
            py = ny;
        }
        SkiaRender.line(c,x + 3,y - 3.6F,x + 3,y - 1.4F,0.9F,color);
        SkiaRender.line(c,x + 3,y - 1.4F,x + 0.8F,y - 1.4F,0.9F,color);
    }
}
