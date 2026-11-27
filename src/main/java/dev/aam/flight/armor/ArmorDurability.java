package dev.aam.flight.armor;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

/**
 * 装甲寿命系统喵：
 *  - 钻石甲初始 7000 点寿命喵
 *  - 受击扣寿命（按伤害量分配喵）
 *  - 减伤 = 全身寿命总和 / 400 %（最高 85% 喵）
 *  - 维修会永久降低上限：上限 -= 磨损量 / 20 喵
 */
public final class ArmorDurability {

    public static final String KEY_CUR = "aam_armor_dur";
    public static final String KEY_MAX = "aam_armor_max";
    public static final double DIAMOND_START = 7000.0;
    public static final double MAX_REDUCTION_PERCENT = 85.0;

    private static final EquipmentSlot[] ARMOR = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private ArmorDurability() {}

    /** 任何可穿戴在护甲槽的物品都算喵 */
    public static boolean supported(ItemStack stack) {
        if (stack.isEmpty()) return false;
        var eq = stack.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
        if (eq == null) return false;
        return eq.slot() == net.minecraft.world.entity.EquipmentSlot.HEAD
                || eq.slot() == net.minecraft.world.entity.EquipmentSlot.CHEST
                || eq.slot() == net.minecraft.world.entity.EquipmentSlot.LEGS
                || eq.slot() == net.minecraft.world.entity.EquipmentSlot.FEET;
    }

    /** 不同材质的初始寿命喵 */
    private static double startValue(ItemStack stack) {
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        if (id.contains("netherite")) return 9000.0;
        if (id.contains("diamond")) return 7000.0;
        if (id.contains("iron")) return 5000.0;
        if (id.contains("chain")) return 4000.0;
        if (id.contains("turtle")) return 4500.0;
        if (id.contains("golden")) return 3000.0;
        if (id.contains("leather")) return 2000.0;
        return 4000.0;
    }

    private static CompoundTag tag(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? new CompoundTag() : data.copyTag();
    }

    private static void write(ItemStack stack, CompoundTag t) {
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
    }

    /** 确保这件装备有寿命数据喵 */
    public static void ensure(ItemStack stack) {
        if (!supported(stack)) return;
        CompoundTag t = tag(stack);
        if (!t.contains(KEY_MAX)) {
            double start = startValue(stack);
            t.putDouble(KEY_MAX, start);
            t.putDouble(KEY_CUR, start);
            write(stack, t);
            rebuildLore(stack);
        }
    }

    /** 只重写「装甲寿命」那一行，别的 lore 原样保留喵 */
    public static void rebuildLore(ItemStack stack) {
        if (!supported(stack)) return;
        var t = tag(stack);
        if (!t.contains(KEY_MAX)) return;
        double cur = t.getDouble(KEY_CUR).orElse(t.getDouble(KEY_MAX).orElse(0.0));
        double mx = t.getDouble(KEY_MAX).orElse(0.0);
        var line = net.minecraft.network.chat.Component.literal(
                String.format("装甲寿命 %s / %s", fmt(cur), fmt(mx)))
                .withStyle(s -> s.withColor(net.minecraft.ChatFormatting.AQUA).withItalic(false));

        // 保留已有 lore（其它模组/本模组自己写的说明），只替换寿命行喵
        java.util.List<net.minecraft.network.chat.Component> lines = new java.util.ArrayList<>();
        var old = stack.get(net.minecraft.core.component.DataComponents.LORE);
        if (old != null) {
            for (var c : old.lines()) {
                if (c.getString().startsWith(LORE_PREFIX)) continue;
                lines.add(c);
            }
        }
        lines.add(line);
        stack.set(net.minecraft.core.component.DataComponents.LORE,
                new net.minecraft.world.item.component.ItemLore(lines));
    }

    private static final String LORE_PREFIX = "装甲寿命";

    private static String fmt(double v) {
        return String.valueOf((long) Math.round(v));
    }
    public static double max(ItemStack stack) {
        ensure(stack);
        CompoundTag t = tag(stack);
        return t.contains(KEY_MAX) ? t.getDouble(KEY_MAX).orElse(DIAMOND_START) : 0.0;
    }

    public static double current(ItemStack stack) {
        ensure(stack);
        CompoundTag t = tag(stack);
        return t.contains(KEY_CUR) ? t.getDouble(KEY_CUR).orElse(0.0) : 0.0;
    }

    // ==================== 只读版本（客户端 HUD 用，绝不写组件喵） ====================

    public static double maxRaw(ItemStack stack) {
        CompoundTag t = tag(stack);
        return t.contains(KEY_MAX) ? t.getDouble(KEY_MAX).orElse(0.0) : startValue(stack);
    }

    public static double currentRaw(ItemStack stack) {
        CompoundTag t = tag(stack);
        return t.contains(KEY_CUR) ? t.getDouble(KEY_CUR).orElse(0.0) : maxRaw(stack);
    }

    /** 只读减伤（不 ensure、不写 lore 喵） */
    public static double reductionPercentRaw(LivingEntity entity) {
        double sum = 0.0;
        for (EquipmentSlot slot : ARMOR) {
            ItemStack st = entity.getItemBySlot(slot);
            if (supported(st)) sum += currentRaw(st);
        }
        return Math.min(MAX_REDUCTION_PERCENT, sum / 400.0);
    }

    private static void setCurrent(ItemStack stack, double value) {
        CompoundTag t = tag(stack);
        double mx = t.contains(KEY_MAX) ? t.getDouble(KEY_MAX).orElse(DIAMOND_START) : DIAMOND_START;
        t.putDouble(KEY_CUR, Math.max(0.0, Math.min(mx, value)));
        write(stack, t);
    }

    /** 全身寿命总和喵 */
    public static double total(LivingEntity entity) {
        double sum = 0.0;
        for (EquipmentSlot slot : ARMOR) {
            ItemStack st = entity.getItemBySlot(slot);
            if (supported(st)) {
                ensure(st);
                sum += current(st);
            }
        }
        return sum;
    }

    /** 减伤百分比（0~85 喵） */
    public static double reductionPercent(LivingEntity entity) {
        return Math.min(MAX_REDUCTION_PERCENT, total(entity) / 400.0);
    }

    /** 受击扣寿命：伤害平均分配到有寿命的装备上喵 */
    public static void onHurt(LivingEntity entity, double damage) {
        int count = 0;
        for (EquipmentSlot slot : ARMOR) {
            if (supported(entity.getItemBySlot(slot))) count++;
        }
        if (count == 0 || damage <= 0) return;
        double share = damage / count;
        for (EquipmentSlot slot : ARMOR) {
            ItemStack st = entity.getItemBySlot(slot);
            if (!supported(st)) continue;
            setCurrent(st, current(st) - share);
            rebuildLore(st);
        }
    }

    /** 修复：返回实际修复量喵 */
    public static double repairAll(LivingEntity entity, double amount) {
        double repaired = 0.0;
        for (EquipmentSlot slot : ARMOR) {
            ItemStack st = entity.getItemBySlot(slot);
            if (!supported(st)) continue;
            double cur = current(st);
            double mx = max(st);
            double add = Math.min(amount, mx - cur);
            if (add <= 0) continue;
            setCurrent(st, cur + add);
            rebuildLore(st);
            repaired += add;
            amount -= add;
            if (amount <= 0) break;
        }
        return repaired;
    }

    /** 维修造成上限磨损：max -= 磨损量 / 20 喵 */
    public static void wearMax(ItemStack stack, double wear) {
        if (!supported(stack) || wear <= 0) return;
        CompoundTag t = tag(stack);
        double mx = t.contains(KEY_MAX) ? t.getDouble(KEY_MAX).orElse(DIAMOND_START) : DIAMOND_START;
        double cur = t.contains(KEY_CUR) ? t.getDouble(KEY_CUR).orElse(mx) : mx;
        double newMax = Math.max(1.0, mx - wear / 20.0);
        t.putDouble(KEY_MAX, newMax);
        t.putDouble(KEY_CUR, Math.min(cur, newMax));
        write(stack, t);
        rebuildLore(stack);
    }

    /** 全身每个部件上限磨损喵 */
    public static void wearMaxAll(LivingEntity entity, double wear) {
        if (wear <= 0) return;
        int count = 0;
        for (EquipmentSlot slot : ARMOR) {
            if (supported(entity.getItemBySlot(slot))) count++;
        }
        if (count == 0) return;
        for (EquipmentSlot slot : ARMOR) {
            ItemStack st = entity.getItemBySlot(slot);
            if (supported(st)) wearMax(st, wear / count);
        }
    }

    /** 全身缺失量喵 */
    public static double missing(LivingEntity entity) {
        double sum = 0.0;
        for (EquipmentSlot slot : ARMOR) {
            ItemStack st = entity.getItemBySlot(slot);
            if (!supported(st)) continue;
            sum += Math.max(0.0, max(st) - current(st));
        }
        return sum;
    }

    public static boolean isPlayer(LivingEntity e) {
        return e instanceof Player;
    }

    public static void tickEnsure(Player player) {
        for (EquipmentSlot slot : ARMOR) {
            ensure(player.getItemBySlot(slot));
        }
    }
}
