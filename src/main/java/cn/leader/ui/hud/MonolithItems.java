package cn.leader.ui.hud;

import cn.injection.accessor.GuiAccessor;
import cn.leader.util.IMinecraft;
import cn.leader.util.player.ItemUtils;
import cn.leader.util.render.MonolithTheme;
import cn.leader.util.render.SkiaRender;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.skija.Canvas;

/** Draw the Skia backing and queue the corresponding vanilla item icons in the same coordinates. */
public final class MonolithItems implements IMinecraft {
    private static final EquipmentSlot[] SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND
    };

    public static GuiGraphicsExtractor graphics() {
        return new GuiGraphicsExtractor(mc, ((GuiAccessor) (Object) mc.gui).clientbase$getGuiRenderState(),
                mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }

    public static void equipment(Canvas canvas, GuiGraphicsExtractor graphics, LivingEntity entity,
                                 float anchorX, float bottom, float scale, float screenWidth, boolean tag) {
        int count = 0;
        for (var slot : SLOTS) {
            if (visible(entity.getItemBySlot(slot), slot, tag)) count++;
        }
        if (count == 0) return;
        float step = tag ? 8.75F : 14F;
        float size = tag ? 5.5F : 9F;
        float h = tag ? 10F : 18F;
        float w = step * count + (tag ? 3F : 8F);
        float left = Math.clamp(tag ? anchorX - w / 2F : anchorX, 2F, Math.max(2F, screenWidth - w - 2F));
        float y = bottom - h;
        if (y < 1F) return;
        if (tag) SkiaRender.roundRect(canvas, left, y, w, h, 2.4F, 0xB409090C);
        else MonolithTheme.panel(canvas, left, y, w, h, 1F);
        float x = left + (w - step * count + step - size) / 2F;
        for (var slot : SLOTS) {
            ItemStack stack = entity.getItemBySlot(slot);
            if (!visible(stack, slot, tag)) continue;
            icon(graphics, stack, x, y + (tag ? 1.3F : 3.5F), size, scale);
            if (stack.isDamageableItem()) {
                float remaining = 1F - Math.clamp((float) stack.getDamageValue() / Math.max(1, stack.getMaxDamage()), 0F, 1F);
                float lineY = bottom - (tag ? 2.25F : 4F), thickness = tag ? 0.8F : 1.25F;
                SkiaRender.rect(canvas, x, lineY, size, thickness, 0xCD05060B);
                SkiaRender.rect(canvas, x, lineY, size * remaining, thickness,
                        remaining > 0.65F ? MonolithTheme.MINT : 0xFF000000 | stack.getBarColor());
            }
            x += step;
        }
    }

    private static boolean visible(ItemStack stack, EquipmentSlot slot, boolean tag) {
        return !stack.isEmpty() && (slot != EquipmentSlot.MAINHAND || tag || stack.isDamageableItem());
    }

    public static void blocks(Canvas canvas, GuiGraphicsExtractor graphics, float cx, float cy, float scale) {
        ItemStack icon = mc.player.getOffhandItem();
        if (!ItemUtils.isValidBlock(icon)) icon = ItemStack.EMPTY;
        int count = icon.getCount();
        var inventory = mc.player.getInventory();
        for (int i = 0; i < 9; i++) {
            var stack = inventory.getItem(i);
            if (!ItemUtils.isValidBlock(stack)) continue;
            if (icon.isEmpty() || i == inventory.getSelectedSlot()) icon = stack;
            count += stack.getCount();
        }
        var font = MonolithTheme.semibold(7.1F);
        String label = count + (count == 1 ? " block" : " blocks");
        float width = font.getStringWidth(label) + (icon.isEmpty() ? 10F : 21F);
        float left = cx - width / 2F;
        MonolithTheme.panel(canvas, left, cy - 8F, width, 16F, 1F);
        if (!icon.isEmpty()) icon(graphics, icon, left + 4F, cy - 4.5F, 9F, scale);
        font.drawStringCenteredY(canvas, label, left + (icon.isEmpty() ? 5F : 16F), cy,
                count == 0 ? MonolithTheme.DANGER : MonolithTheme.TEXT, true);
    }

    private static void icon(GuiGraphicsExtractor graphics, ItemStack stack, float x, float y, float size, float scale) {
        graphics.pose().pushMatrix();
        try {
            graphics.pose().scale(scale).translate(x, y).scale(size / 16F);
            graphics.item(stack, 0, 0);
        } finally {
            graphics.pose().popMatrix();
        }
    }

    private MonolithItems() {}
}
