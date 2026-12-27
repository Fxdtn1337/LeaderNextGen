package cn.leader.module.impl.visual;

import cn.injection.accessor.GuiAccessor;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.MultiBoolValue;
import cn.leader.ui.hud.ColdMist;
import cn.leader.ui.hud.Drag;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.RaindropTheme;
import cn.leader.util.render.SkiaRender;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.skija.Canvas;

import java.util.Arrays;

public final class MaterialBar extends Drag {
    private final MultiBoolValue resources = new MultiBoolValue("Resources",
            new BoolValue("Iron Ingot", true), new BoolValue("Gold Ingot", true),
            new BoolValue("Diamond", true), new BoolValue("Emerald", true));
    private final BoolValue showEmpty = new BoolValue("Show Empty", false);
    private final int[] counts = new int[resources.getValues().size()];
    private ItemStack[] icons;

    public MaterialBar() {
        super("MaterialBar");
        setDescription("Show inventory resource counts");
        percentX = 0.5F;
        percentY = 0.78F;
        setMonolithPosition(percentX, percentY);
        width = height = 0F;
    }

    @Override
    protected float horizontalAnchor() {
        return 0.5F;
    }

    @Override
    public void render(Canvas canvas) {
        width = height = 0F;
        if (mc.player == null || mc.level == null || mc.player.isSpectator()) return;
        boolean editing = mc.gui.screen() instanceof ChatScreen;
        if (!editing && mc.gui.screen() != null) return;
        // Item components are available only after client initialization.
        if (icons == null) {
            icons = new ItemStack[]{new ItemStack(Items.IRON_INGOT), new ItemStack(Items.GOLD_INGOT),
                    new ItemStack(Items.DIAMOND), new ItemStack(Items.EMERALD)};
        }
        Arrays.fill(counts, 0);
        for (var stack : mc.player.getInventory().getNonEquipmentItems()) {
            if (stack.isEmpty()) continue;
            for (int i = 0; i < icons.length; i++) {
                if (stack.is(icons[i].getItem())) counts[i] += stack.getCount();
            }
        }

        var font = MonolithTheme.semibold(6.5F);
        boolean zeros = editing || showEmpty.getValue();
        float cell = 17F;
        int visible = 0;
        for (int i = 0; i < counts.length; i++) {
            if (!resources.getValues().get(i).getValue() || (!zeros && counts[i] == 0)) continue;
            cell = Math.max(cell, 11F + font.getStringWidth(Integer.toString(counts[i])));
            visible++;
        }
        if (visible == 0) return;
        width = visible * cell + 6F;
        height = 18F;
        fitToScreen();
        if (RaindropTheme.active()) ColdMist.panel(canvas, getLeft(), renderY, width, height, 1F);
        else if (MonolithTheme.hudStyle()) MonolithTheme.panel(canvas, getLeft(), renderY, width, height, 1F, true);
        else {
            SkiaRender.blurredRoundRect(canvas, getLeft(), renderY + 0.7F, width, height,
                    MonolithTheme.RADIUS, 6F, 0x6201040A);
            SkiaRender.roundRect(canvas, getLeft(), renderY, width, height, MonolithTheme.RADIUS, MonolithTheme.SURFACE);
        }

        var graphics = new GuiGraphicsExtractor(mc, ((GuiAccessor) (Object) mc.gui).clientbase$getGuiRenderState(),
                mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        float x = getLeft() + 4F;
        for (int i = 0; i < icons.length; i++) {
            if (!resources.getValues().get(i).getValue() || (!zeros && counts[i] == 0)) continue;
            graphics.pose().pushMatrix();
            try {
                graphics.pose().scale(drawingScale()).translate(x, renderY + 3.5F).scale(0.58F);
                graphics.item(icons[i], 0, 0);
            } finally {
                graphics.pose().popMatrix();
            }
            font.drawStringCenteredY(canvas, Integer.toString(counts[i]), x + 9F, renderY + 13.4F, MonolithTheme.TEXT, true);
            x += cell;
        }
    }
}
