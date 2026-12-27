package cn.leader.ui.clickgui;

import cn.leader.module.value.impl.NumberValue;
import cn.leader.ui.clickgui.components.ValueComponent;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.SkiaRender;
import org.jetbrains.skija.Canvas;

final class MonolithRange extends ValueComponent {
    private final NumberValue lower;
    final NumberValue upper;
    private NumberValue active;

    MonolithRange(NumberValue lower, NumberValue upper) {
        super(lower);
        this.lower = lower;
        this.upper = upper;
    }

    @Override public float getHeight() { return 25F; }
    @Override public boolean isDragging() { return active != null; }

    private float fraction(NumberValue v) {
        return (v.getValue() - v.getMin()) / Math.max(1F, v.getMax() - v.getMin());
    }

    private void drag(float mx, float x, float width) {
        float ratio = Math.clamp((mx - x - 5F) / (width - 10F), 0F, 1F);
        float value = active.getMin() + ratio * (active.getMax() - active.getMin());
        if (active.getInc() > 0) value = active.getMin()
                + Math.round((value - active.getMin()) / active.getInc()) * active.getInc();
        if (active == lower) lower.setValue(Math.min(upper.getValue(), value));
        else upper.setValue(Math.max(lower.getValue(), value));
    }

    @Override
    public float render(Canvas canvas, float mx, float my, float x, float y, float width, float alpha) {
        if (active != null) drag(mx, x, width);
        var label = MonolithTheme.semibold(8F);
        var number = MonolithTheme.semibold(8.1F);
        label.drawStringCenteredY(canvas, "CPS", x + 5, y + 8, MonolithTheme.TEXT, false);
        String range = Math.round(lower.getValue()) + " ~ " + Math.round(upper.getValue());
        number.drawStringCenteredY(canvas, range, x + width - 5 - number.getStringWidth(range), y + 8, 0xFFB0F978, false);
        float lo = x + 5 + (width - 10) * fraction(lower);
        float hi = x + 5 + (width - 10) * fraction(upper);
        SkiaRender.roundRect(canvas, x + 5, y + 17.5F, width - 10, 2.5F, 1, MonolithTheme.TRACK);
        MonolithTheme.sliderLight(canvas, lo, y + 17.5F, hi - lo, MonolithTheme.LIME, alpha);
        if (hi > lo) SkiaRender.horizontalGradient(canvas, lo, y + 17.5F, hi - lo, 2.5F, 1,
                MonolithTheme.LIME, 0xFFB0F978);
        SkiaRender.circle(canvas, lo, y + 18.75F, 3.1F, 0xFFFFFFFF);
        SkiaRender.circle(canvas, hi, y + 18.75F, 3.1F, 0xFFFFFFFF);
        return getHeight();
    }

    @Override
    public void mouseClicked(float mx, float my, int button, float x, float y, float width) {
        if (button != 0) return;
        float middle = (fraction(lower) + fraction(upper)) * 0.5F;
        active = mx < x + 5 + (width - 10) * middle ? lower : upper;
        drag(mx, x, width);
    }

    @Override public void mouseReleased(float x, float y, int button) {
        if (button == 0) active = null;
    }
}
