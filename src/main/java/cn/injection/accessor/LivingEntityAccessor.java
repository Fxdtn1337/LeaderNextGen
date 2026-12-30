package cn.injection.accessor;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntity.class)
public interface LivingEntityAccessor {

    @Invoker("getJumpPower")
    float leaderNextgen$getJumpPower();

    @Accessor("noJumpDelay")
    void setJumpCooldown(int val);
    @Accessor("attackStrengthTicker")
    int leader$attackTicks();

    @Accessor("attackStrengthTicker")
    void leader$attackTicks(int ticks);

    @Accessor("speed")
    float leader$movementSpeed();
}
