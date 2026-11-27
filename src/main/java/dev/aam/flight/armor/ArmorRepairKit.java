package dev.aam.flight.armor;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 装甲维修包喵：
 *  - 使用后按「缺失量 / 100 秒」修复（逐 tick 回补喵）
 *  - 消耗数量 = ceil(缺失量 / 1000) 个喵
 *  - 维修后上限降低：max -= 缺失量 / 20 喵
 */
public class ArmorRepairKit extends Item {

    private static final Map<UUID, Repair> REPAIRS = new HashMap<>();

    /** 一次维修任务喵：repaired 记录已经修好的量喵 */
    private static final class Repair {
        final double remaining;      // 本次计划修复的总量喵
        final double ratePerTick;    // 每 tick 修多少喵
        final long endTick;          // 预计结束 tick 喵
        double repaired = 0.0;       // 实际已修复喵

        Repair(double remaining, double ratePerTick, long endTick) {
            this.remaining = remaining;
            this.ratePerTick = ratePerTick;
            this.endTick = endTick;
        }
    }

    public ArmorRepairKit(Properties props) {
        super(props);
    }

    @Override
    public InteractionResult use(net.minecraft.world.level.Level level, Player player, InteractionHand hand) {
        ItemStack kit = player.getItemInHand(hand);
        if (!(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;

        double missing = ArmorDurability.missing(player);
        if (missing <= 0.01) {
            sp.displayClientMessage(Component.literal("§e[装甲] 你的护甲是满的喵"), true);
            return InteractionResult.SUCCESS;
        }

        int need = (int) Math.ceil(missing / 1000.0);
        if (!sp.isCreative() && kit.getCount() < need) {
            sp.displayClientMessage(Component.literal("§c[装甲] 需要 " + need + " 个维修包喵"), true);
            return InteractionResult.SUCCESS;
        }
        if (!sp.isCreative()) kit.shrink(need);

        double seconds = missing / 100.0;
        long ticks = Math.max(20L, (long) Math.ceil(seconds * 20.0));
        double rate = missing / ticks;
        REPAIRS.put(sp.getUUID(), new Repair(missing, rate,
                sp.level().getGameTime() + ticks));

        sp.displayClientMessage(Component.literal(String.format(
                "§a[装甲] 开始维修喵：约 %.1f 秒（消耗 %d 个维修包喵）", seconds, need)), true);
        return InteractionResult.SUCCESS;
    }

    /** 服务端每 tick 推进维修喵 */
    public static void tick(net.minecraft.server.MinecraftServer server) {
        if (REPAIRS.isEmpty()) return;
        REPAIRS.entrySet().removeIf(e -> {
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null) return true;
            Repair r = e.getValue();
            if (p.level().getGameTime() >= r.endTick) {
                // 补齐最后一点；磨损按「计划修复量」算，不能按最后一次实际修到的量算喵
                r.repaired += ArmorDurability.repairAll(p, Math.max(0.0, r.remaining - r.repaired));
                double done = r.repaired;
                ArmorDurability.wearMaxAll(p, done);   // 修多少就磨多少上限喵
                p.displayClientMessage(Component.literal(String.format(
                        "§a[装甲] 维修完成喵：修复 %.0f 点，上限降低 %.0f 喵",
                        done, done / 20.0)), true);
                return true;
            }
            r.repaired += ArmorDurability.repairAll(p, r.ratePerTick);
            return false;
        });
    }

    public static boolean repairing(Player p) {
        return REPAIRS.containsKey(p.getUUID());
    }
}
