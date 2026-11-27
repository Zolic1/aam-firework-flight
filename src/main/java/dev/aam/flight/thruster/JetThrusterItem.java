package dev.aam.flight.thruster;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 推进装置（鞋类喵）：
 *  - 穿在脚上（合金鞋逻辑喵），耐久条 = 能量条喵
 *  - 未穿戴时缓慢回能（0.1 秒 +1 喵）
 *  - 穿戴且离地时沿视线加速，每秒 -13 能量喵
 *  - 能量耗尽需脱下回能喵
 */
public class JetThrusterItem extends Item {

    public static final int MAX_ENERGY = 1000;
    public static final double DRAIN_PER_SECOND = 13.0;

    public JetThrusterItem(Properties props) {
        super(props);
    }

    public static int energy(ItemStack stack) {
        int max = stack.getOrDefault(DataComponents.MAX_DAMAGE, MAX_ENERGY);
        int dmg = stack.getOrDefault(DataComponents.DAMAGE, 0);
        return Math.max(0, max - dmg);
    }

    public static void setEnergy(ItemStack stack, double value) {
        int max = stack.getOrDefault(DataComponents.MAX_DAMAGE, MAX_ENERGY);
        int v = (int) Math.round(Math.max(0.0, Math.min(max, value)));
        stack.set(DataComponents.DAMAGE, max - v);
    }

    /** 每服务端 tick 调用喵 */
    public static void tickPlayer(ServerPlayer player) {
        ItemStack boots = player.getItemBySlot(EquipmentSlot.FEET);
        boolean worn = boots.getItem() instanceof JetThrusterItem;

        if (worn) {
            double e = energy(boots);
            if (e > 0.0 && !player.onGround()) {
                var look = player.getLookAngle();
                var motion = player.getDeltaMovement();
                double target = 5.0;
                if (motion.lengthSqr() < target * target) {
                    var next = motion.add(look.scale(0.12));
                    if (next.lengthSqr() > target * target) next = next.normalize().scale(target);
                    player.setDeltaMovement(next);
                    player.hurtMarked = true;
                }
                if (player.level() instanceof ServerLevel level) {
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME,
                            player.getX(), player.getY() + 0.2, player.getZ(),
                            2, 0.12, 0.12, 0.12, 0.01);
                }
                setEnergy(boots, e - DRAIN_PER_SECOND / 20.0);
            }
            return;
        }

        // 未穿戴：背包里缓慢回能喵（0.1 秒 +1 喵）
        if (player.tickCount % 2 != 0) return;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack st = player.getInventory().getItem(i);
            if (!(st.getItem() instanceof JetThrusterItem)) continue;
            int e = energy(st);
            if (e < MAX_ENERGY) setEnergy(st, e + 1);
        }
    }

    public static boolean wearing(Player player) {
        return player.getItemBySlot(EquipmentSlot.FEET).getItem() instanceof JetThrusterItem;
    }
}
