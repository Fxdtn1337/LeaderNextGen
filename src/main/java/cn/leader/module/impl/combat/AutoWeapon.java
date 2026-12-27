package cn.leader.module.impl.combat;

import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.util.player.InventoryUtils;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

public final class AutoWeapon extends Module {
    private final BoolValue axe = new BoolValue("Axe", true);

    public AutoWeapon() {
        super("AutoWeapon", Category.Combat);
        setDescription("Select the hotbar weapon with the highest 1.8 melee damage");
    }

    public void selectWeapon(Inventory inventory) {
        int selected = inventory.getSelectedSlot();
        int bestSlot = selected;
        float bestDamage = 0F;

        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty() || !isCandidate(stack)) continue;

            float damage = InventoryUtils.getWeaponDamage(stack);
            if (damage > bestDamage || (slot == selected && damage == bestDamage)) {
                bestDamage = damage;
                bestSlot = slot;
            }
        }

        if (bestSlot != selected) inventory.setSelectedSlot(bestSlot);
    }

    private boolean isCandidate(ItemStack stack) {
        return stack.is(ItemTags.SWORDS) || (axe.getValue()
                && (stack.is(ItemTags.AXES) || stack.is(ItemTags.PICKAXES) || stack.is(ItemTags.SHOVELS)));
    }
}
