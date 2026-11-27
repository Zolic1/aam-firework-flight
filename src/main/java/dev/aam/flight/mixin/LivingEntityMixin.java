package dev.aam.flight.mixin;

import dev.aam.flight.armor.ArmorDurability;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** 装甲寿命喵：减伤 + 受击扣寿命喵 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

    @ModifyVariable(method = "hurtServer", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private float aam$armorReduce(float amount) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!(self instanceof net.minecraft.world.entity.player.Player)) return amount;   // 只算玩家喵
        double percent = ArmorDurability.reductionPercent(self);
        if (percent <= 0.0) return amount;
        return (float) (amount * (1.0 - percent / 100.0));
    }

    @Inject(method = "hurtServer", at = @At("HEAD"))
    private void aam$armorWear(ServerLevel level, DamageSource source, float amount,
                               CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (amount <= 0.0f) return;
        if (!(self instanceof net.minecraft.world.entity.player.Player)) return;   // 只算玩家喵
        // 和原版 hurtServer 同款前置判定：免疫 / 无敌帧内不掉寿命喵
        if (self.isInvulnerableTo(level, source)) return;
        if (self.invulnerableTime > 10.0f
                && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_COOLDOWN)) return;
        ArmorDurability.onHurt(self, amount);
    }
}
