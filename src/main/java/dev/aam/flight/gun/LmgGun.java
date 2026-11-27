package dev.aam.flight.gun;

import dev.aam.flight.AamConfig;
import dev.aam.flight.ModItems;
import dev.aam.flight.item.ItemStats;
import dev.aam.flight.score.Scores;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 轻机枪（真·物品枪喵）：
 *  - 手持即用：按住右键 15 发/秒，子弹 280 格/秒
 *  - 弹夹 1200 发（存在物品 NBT 里）
 *  - 弹尽 → 3.2 秒换弹，消耗角色分数 1200 分
 *  - 弹药物品在背包里自动兑换成分数（1 个 = 1 分喵）
 *  - 活动栏显示「弹药 / 分数」
 */
public final class LmgGun {

    private static final ResourceKey<Enchantment> LMG_KEY =
            ResourceKey.create(Registries.ENCHANTMENT, Identifier.fromNamespaceAndPath("lmg", "lmg"));
    private static final ResourceKey<Enchantment> TRACER_KEY =
            ResourceKey.create(Registries.ENCHANTMENT, Identifier.fromNamespaceAndPath("tracer", "tracer"));

    private static final String TAG_MAG = "aam_mag";

    private static final Map<UUID, Double> TIMER = new HashMap<>();
    private static final Map<UUID, Integer> RELOAD_PENDING = new HashMap<>();
    private static final java.util.Set<UUID> RELOADING = new java.util.HashSet<>();
    private static final Map<UUID, Long> RELOAD_END = new HashMap<>();
    private static final Map<UUID, Long> LAST_SHOT = new HashMap<>();
    private static final Map<UUID, Double> CHARGE = new HashMap<>();
    private static final Map<UUID, Long> NEXT_SHOT = new HashMap<>();
    private static final Map<UUID, Integer> SHOTS = new HashMap<>();

    private LmgGun() {}

    public static int lmgLevel(Level level, ItemStack stack) {
        return enchLevel(level, stack, LMG_KEY);
    }

    public static int tracerLevel(Level level, ItemStack stack) {
        return enchLevel(level, stack, TRACER_KEY);
    }

    private static int enchLevel(Level level, ItemStack stack, ResourceKey<Enchantment> key) {
        // level 可能为 null（GUI 槽位 mayPlace 等场景喵）→ 用静态注册表兜底喵
        if (level == null) return 0;   // 没有世界就不读附魔喵（GUI 槽位判定用喵）
        var lookup = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var holder = lookup.get(key);
        if (holder.isEmpty()) return 0;
        return EnchantmentHelper.getItemEnchantmentLevel(holder.get(), stack);
    }

    /** 这把物品是不是「枪」喵（level 可为 null 喵） */
    public static boolean isGun(Level level, ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.is(ModItems.LMG_GUN)) return true;
        // 无 level 时先看物品本身是不是本模组枪械（避免读附魔 NPE 喵）
        if (level == null) {
            var key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
            return key != null && key.getNamespace().equals("aamflight")
                    && !key.getPath().equals("lmg_gun")
                    && (key.getPath().endsWith("_rifle") || key.getPath().endsWith("_mg")
                        || key.getPath().endsWith("_cannon") || key.getPath().endsWith("_sniper")
                        || key.getPath().endsWith("_pistol") || key.getPath().endsWith("_launcher")
                        || key.getPath().endsWith("_shotgun") || key.getPath().endsWith("_gun")
                        || key.getPath().endsWith("_sprayer") || key.getPath().endsWith("_railgun"));
        }
        return lmgLevel(level, stack) > 0;
    }

    // ==================== 弹夹存取喵 ====================

    public static int getMag(ItemStack stack) {
        int fallback = Math.max(0, Math.min(100000, ItemStats.effectiveInt(stack, "lmg_mag")));
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return fallback;
        CompoundTag tag = data.copyTag();
        return tag.contains(TAG_MAG) ? tag.getInt(TAG_MAG).orElse(fallback) : fallback;
    }

    public static void setMag(ItemStack stack, int value) {
        int v = Math.max(0, Math.min(100000, value));
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
        tag.putInt(TAG_MAG, v);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    // ==================== 每 tick 驱动喵 ====================

    public static void tickHeld(ServerPlayer player) {
        ItemStack stack = player.getMainHandItem();
        if (!isGun(player.level(), stack)) {
            RELOAD_PENDING.remove(player.getUUID());
            return;
        }

        ItemStats.ensureLore(stack);

        long now = player.level().getGameTime();
        int mag = getMag(stack);

        // ---- 换弹中：活动栏显示倒计时喵（不再用物品冷却）----
        if (RELOADING.contains(player.getUUID())) {
            long end = RELOAD_END.getOrDefault(player.getUUID(), now);
            if (now < end) {
                if (now % Math.max(1, dev.aam.flight.AamConfig.hudInterval) == 0) {
                    int total = Math.max(1, (int) ItemStats.effective(stack, "lmg_reload"));
                    double done = 1.0 - Math.min(1.0, (double) (end - now) / total);
                    player.displayClientMessage(net.minecraft.network.chat.Component.translatable("aamflight.hud.reloading", bar(done), String.format("%.1f", (end - now) / 20.0)), true);
                }
                return;
            }
            // 换弹完成 → 装填喵
            RELOADING.remove(player.getUUID());
            RELOAD_END.remove(player.getUUID());
            Integer pending = RELOAD_PENDING.remove(player.getUUID());
            if (pending != null) {
                setMag(stack, pending);
                mag = pending;
                ((ServerLevel) player.level()).playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.CROSSBOW_LOADING_END, SoundSource.PLAYERS, 1.0f, 0.9f);
            }
        }

        // ---- 弹尽：扣分数 + 开始换弹喵 ----
        if (mag <= 0) {
            if (now % 4 == 0) {
                player.displayClientMessage(Scores.get(player) <= 0
                        ? net.minecraft.network.chat.Component.translatable("aamflight.hud.empty_no_score")
                        : net.minecraft.network.chat.Component.translatable("aamflight.hud.empty"), true);
            }
            if (Scores.get(player) > 0) {
                int got = Scores.spendUpTo(player, (int) ItemStats.effective(stack, "lmg_cost"));
                RELOAD_PENDING.put(player.getUUID(), got);
                RELOADING.add(player.getUUID());
                RELOAD_END.put(player.getUUID(),
                        now + Math.max(2, (int) ItemStats.effective(stack, "lmg_reload")));
            }
            return;
        }

        // ---- 蓄力条：满 1 条才能发射喵 ----
        int bars = Math.max(1, Math.min(8, ItemStats.effectiveInt(stack, "lmg_bars")));
        int defense = ItemStats.effectiveInt(stack, "lmg_def");
        double rps = Math.max(0.05, ItemStats.effective(stack, "lmg_rps"));
        if (defense == 2) rps *= 0.5;   // 半自卫：攻速减半喵
        double fillPerTick = rps / 20.0;                       // 每 tick 充能喵
        // 上限给到 bars+1：只 clamp 到 bars 会把不足一条的余量吃掉，
        // 15 发/秒的枪会实际只打 10 发/秒喵。
        double chargeCap = bars + 1.0;
        double charge = Math.min(chargeCap, CHARGE.getOrDefault(player.getUUID(), bars * 1.0) + fillPerTick);
        double fireInterval = Math.max(1.0, 20.0 / rps);

        // ---- 射击：条满 + 过了连发间隔才能打喵 ----
        if (FireState.isFiring(player) && defense != 1) {
            long next = NEXT_SHOT.getOrDefault(player.getUUID(), 0L);
            if (charge >= 1.0 && now >= next && getMag(stack) > 0) {
                if (shoot(player, stack, Math.max(1, lmgLevel(player.level(), stack)))) {
                    setMag(stack, getMag(stack) - 1);
                    charge -= 1.0;                             // 消耗一条喵
                    LAST_SHOT.put(player.getUUID(), now);
                    // 多连发武器：两发之间 0.2 秒（可调喵）
                    NEXT_SHOT.put(player.getUUID(),
                            now + (bars > 1 ? Math.max(0, (int) ItemStats.effective(stack, "lmg_lockout")) : 0));
                }
            }
        }
        // ---- 自卫模式：自动攻击身后的非友方实体（不耗子弹喵）----
        if (defense == 1) {
            long nextPassive = NEXT_SHOT.getOrDefault(player.getUUID(), 0L);
            if (now >= nextPassive) {
                LivingEntity behind = findBehindTarget(player, ItemStats.effective(stack, "lmg_range"));
                if (behind != null) {
                    Vec3 aim = behind.getEyePosition().subtract(player.getEyePosition()).normalize();
                    shoot(player, stack, Math.max(1, lmgLevel(player.level(), stack)), aim);
                    NEXT_SHOT.put(player.getUUID(), now + Math.max(1, (long) (20.0 / Math.max(0.05, rps))));
                }
            }
        }
        CHARGE.put(player.getUUID(), Math.max(0.0, Math.min(chargeCap, charge)));

        // ---- 活动栏（多条进度条喵）----
        if (now % Math.max(1, dev.aam.flight.AamConfig.hudInterval) == 0) {
            StringBuilder barText = new StringBuilder();
            double c = CHARGE.getOrDefault(player.getUUID(), 0.0);
            for (int i = 0; i < bars; i++) {
                if (i > 0) barText.append(' ');
                barText.append(bar(Math.max(0.0, Math.min(1.0, c - i))));
            }
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("aamflight.hud.ammo",
                    getMag(stack), ItemStats.effectiveInt(stack, "lmg_mag"), Scores.get(player), barText.toString()), true);
        }
    }

    /** 找身后最近的非友方实体喵（自卫模式用喵） */
    private static LivingEntity findBehindTarget(ServerPlayer player, double range) {
        ServerLevel level = (ServerLevel) player.level();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        LivingEntity best = null;
        double bestDist = Math.max(1.0, range);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(Math.max(1.0, range)),
                e -> e != player && e.isAlive() && !e.isSpectator() && !e.isAlliedTo(player))) {
            Vec3 d = e.getEyePosition().subtract(eye);
            double dist = d.length();
            if (dist > bestDist || dist < 0.5) continue;
            if (d.normalize().dot(look) > -0.2) continue;   // 必须在身后喵
            bestDist = dist;
            best = e;
        }
        return best;
    }
    /** 按右键不再加信用（改由蓄力条控制喵） */
    public static void onPress(ServerPlayer player) {
        // 空实现：条满才发射喵
    }
    /** 十格进度条喵 */
    private static String bar(double p) {
        int n = (int) Math.round(Math.max(0.0, Math.min(1.0, p)) * 10);
        return "█".repeat(n) + "░".repeat(10 - n);
    }

    /** 是否正在换弹喵（右键拦截用） */
    public static boolean isReloading(ServerPlayer player) {
        return RELOADING.contains(player.getUUID());
    }

    /** 背包里的弹药物品自动兑换成分数（1:1）喵 */
    public static void absorbAmmo(ServerPlayer player) {
        var inv = player.getInventory();
        int converted = 0;
        for (int i = 0; i < inv.getContainerSize() && converted < Math.max(1, (int) dev.aam.flight.AamConfig.ammoRate); i++) {
            ItemStack s = inv.getItem(i);
            if (s.is(ModItems.AMMO)) {
                int n = s.getCount();
                s.setCount(0);
                converted += n;
            }
        }
        if (converted > 0) {
            Scores.add(player, converted);
        }
    }

    public static void reset(ServerPlayer player) {
        TIMER.remove(player.getUUID());
    }

    // ==================== 开火喵 ====================

    private static boolean shoot(ServerPlayer player, ItemStack stack, int lmgLevel) {
        return shoot(player, stack, lmgLevel, null);
    }

    private static boolean shoot(ServerPlayer player, ItemStack stack, int lmgLevel, Vec3 aim) {
        ServerLevel level = (ServerLevel) player.level();
        Vec3 eye = player.getEyePosition().add(0.0, -0.08, 0.0);
        Vec3 dir = (aim != null ? aim : player.getLookAngle()).normalize();

        // 子弹类型喵（1~5）
        BulletType bulletType = BulletType.of(ItemStats.effectiveInt(stack, "lmg_bullet_type"));

        // 尾迹间隔：类型自带；lmg_tracer > 0 时手动覆盖喵
        int overrideEvery = ItemStats.effectiveInt(stack, "lmg_tracer");
        int tracerEvery = overrideEvery > 0 ? overrideEvery : bulletType.tracerEvery();
        if (alwaysTracer(stack) && tracerEvery == 0) tracerEvery = 1;   // 特殊枪每发都有喵
        int shotNo = SHOTS.merge(player.getUUID(), 1, Integer::sum);
        if (tracerEvery > 0 && (shotNo % tracerEvery) != 0) tracerEvery = 0;

        // ==================== 枪械类型喵 ====================
        int gunType = gunType(stack);

        // 2 导弹 / 3 火箭弹 / 4 榴弹 / 5 电磁动能弹 → 发射实体喵
        if (gunType >= 2 && gunType <= 5) {
            boolean guided = gunType == 2;
            boolean gravity = gunType == 4;
            boolean kinetic = gunType == 5;

            String salvoKey = (gunType == 2) ? "msalvo" : "rsalvo";
            int salvo = ItemStats.effectiveInt(stack, salvoKey);
            if (!ItemStats.hasBase(stack, salvoKey)) {
                // 没单独给这一类设过齐射数时，另一类设过就借用喵
                int other = ItemStats.effectiveInt(stack, (gunType == 2) ? "rsalvo" : "msalvo");
                if (other > salvo) salvo = other;
            }
            salvo = Math.max(1, Math.min(32, salvo));

            for (int i = 0; i < salvo; i++) {
                var proj = new dev.aam.flight.AamMissile(dev.aam.flight.ModEntities.AAM_MISSILE, level);
                proj.setOwner(player);
                proj.setFromStack(stack);
                proj.unguided = !guided;
                proj.ballistic = gravity;             // 榴弹：手动加重力喵
                proj.kineticBreak = kinetic;          // 电磁弹：只破坏 1 格喵
                proj.setPos(eye.x, eye.y, eye.z);
                proj.setNoGravity(gravity);           // 榴弹自己算重力喵

                Vec3 launchDir = dir;
                if (salvo > 1) {
                    Vec3 side = dir.cross(new Vec3(0.0, 1.0, 0.0));
                    if (side.lengthSqr() < 1.0E-4) side = new Vec3(1.0, 0.0, 0.0);
                    side = side.normalize();
                    double spread = (i - (salvo - 1) / 2.0) * 0.035;
                    launchDir = dir.add(side.scale(spread)).normalize();
                }
                double launch = kinetic ? 6.0 : (gravity ? 1.4 : 2.2);
                proj.setDeltaMovement(launchDir.scale(launch));
                level.addFreshEntity(proj);
            }
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.CROSSBOW_SHOOT, SoundSource.PLAYERS, 1.0f,
                    kinetic ? 1.6f : 0.7f);
            return true;
        }

        // 榴弹发射器：打出去的是模组导弹喵
        if (isLauncher(stack)) {
            var missile = new dev.aam.flight.AamMissile(dev.aam.flight.ModEntities.AAM_MISSILE, level);
            missile.setOwner(player);
            missile.setFromStack(stack);
            missile.setPos(eye.x, eye.y, eye.z);
            missile.setDeltaMovement(dir.scale(2.0));
            level.addFreshEntity(missile);
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.CROSSBOW_SHOOT, SoundSource.PLAYERS, 1.0f, 0.6f);
            return true;
        }

        double spread = Math.max(0.0, Math.min(180.0, ItemStats.effective(stack, "lmg_spread")));
        int pellets = Math.max(1, Math.min(64, ItemStats.effectiveInt(stack, "lmg_pellets")));

        double speedPerTick = ItemStats.effective(stack, "lmg_bspeed") / 20.0;
        float damage = ItemStats.effectiveFloat(stack, "lmg_dmg");
        double range = ItemStats.effective(stack, "lmg_range");
        int pierce = Math.max(1, Math.min(64, ItemStats.effectiveInt(stack, "lmg_pierce")));

        // 1 激光：发射瞬间判定喵（hitscan 喵），支持弹丸数喵
        if (gunType == 1) {
            int beamCount = Math.max(1, Math.min(16, ItemStats.effectiveInt(stack, "lmg_pellets")));
            double beamSpread = Math.max(0.0, Math.min(180.0, ItemStats.effective(stack, "lmg_spread")));
            for (int b = 0; b < beamCount; b++) {
                Vec3 beamDir = beamSpread > 0.0 ? applySpread(dir, beamSpread, player.getRandom()) : dir;
                laserShot(level, player, stack, eye, beamDir, damage, range);
            }
            return true;
        }

        // 6 榴弹机枪：命中必爆喵
        double boom = Math.max(0.0, Math.min(30.0, ItemStats.effective(stack, "lmg_boom")));
        if (gunType == 6 && boom <= 0.0) boom = 2.0;

        // 单次发射 N 发，每发独立算偏移喵
        for (int i = 0; i < pellets; i++) {
            Vec3 pelletDir = spread > 0.0 ? applySpread(dir, spread, player.getRandom()) : dir;
            BulletManager.spawn(level, player, eye, pelletDir,
                    speedPerTick, damage, range, pierce,
                    tracerEvery, bulletType.tracerParticle(),
                    bulletType.igniteChance(), bulletType.armorPen(),
                    Math.max(0, Math.min(1200, ItemStats.effectiveInt(stack, "lmg_freeze"))),
                    Math.max(0.0, Math.min(60.0, ItemStats.effective(stack, "lmg_poison"))),
                    Math.max(0.0, Math.min(16.0, ItemStats.effective(stack, "lmg_chain"))),
                    Math.max(0, Math.min(32, ItemStats.effectiveInt(stack, "lmg_chain_n"))),
                    boom,
                    Math.max(0.0, Math.min(1.0, ItemStats.effective(stack, "lmg_homing"))));
        }

        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.CROSSBOW_SHOOT, SoundSource.PLAYERS, 0.7f, 1.25f);
        return true;
    }

        /** 一束激光的命中结算（穿透 / 冰冻 / 中毒 / 连锁 / 爆炸喵） */
    private static void laserShot(ServerLevel level, ServerPlayer player, ItemStack stack,
                                  Vec3 eye, Vec3 dir, float damage, double range) {
        double beamRange = Math.max(range, 128.0);
        Vec3 end = eye.add(dir.scale(beamRange));
        var blockHit = level.clip(new net.minecraft.world.level.ClipContext(
                eye, end, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        Vec3 hitPos = blockHit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                ? blockHit.getLocation() : end;

        int laserPierce = Math.max(1, Math.min(64, ItemStats.effectiveInt(stack, "lmg_pierce")));
        double laserFreeze = Math.max(0.0, Math.min(1200.0, ItemStats.effectiveInt(stack, "lmg_freeze")));
        double laserPoison = Math.max(0.0, Math.min(60.0, ItemStats.effective(stack, "lmg_poison")));
        double laserChain = Math.max(0.0, Math.min(16.0, ItemStats.effective(stack, "lmg_chain")));
        int laserChainN = Math.max(0, Math.min(32, ItemStats.effectiveInt(stack, "lmg_chain_n")));
        double laserBoom = Math.max(0.0, Math.min(30.0, ItemStats.effective(stack, "lmg_boom")));

        var hits = level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                new net.minecraft.world.phys.AABB(eye, hitPos).inflate(0.6),
                en -> en != player && en.isAlive() && !en.isSpectator() && !en.isAlliedTo(player));
        hits.sort(java.util.Comparator.comparingDouble(en -> en.distanceToSqr(eye)));

        int pierced = 0;
        for (var living : hits) {
            if (pierced >= laserPierce) break;
            if (living.getBoundingBox().inflate(0.4).clip(eye, hitPos).isEmpty()) continue;
            living.hurtServer(level, level.damageSources().playerAttack(player), damage);
            if (laserFreeze > 0) {
                living.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.SLOWNESS, (int) laserFreeze, 2));
            }
            if (laserPoison > 0) {
                living.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.POISON, (int) (laserPoison * 20), 0));
            }
            if (laserChain > 0 && laserChainN > 0) {
                for (var near : level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                        living.getBoundingBox().inflate(laserChain),
                        en -> en != living && en != player && en.isAlive() && !en.isSpectator())) {
                    near.hurtServer(level, level.damageSources().playerAttack(player), (float) (damage * 0.5));
                    if (--laserChainN <= 0) break;
                }
            }
            if (laserBoom > 0) {
                level.explode(player, living.getX(), living.getY(), living.getZ(), (float) laserBoom,
                        net.minecraft.world.level.Level.ExplosionInteraction.NONE);
            }
            pierced++;
            hitPos = living.getBoundingBox().getCenter();
        }

        double dist = eye.distanceTo(hitPos);
        int steps = (int) Math.min(160, Math.max(4, dist * 2.0));
        for (int i = 0; i <= steps; i++) {
            Vec3 p = eye.add(hitPos.subtract(eye).scale(i / (double) Math.max(1, steps)));
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD,
                    p.x, p.y, p.z, 1, 0.0, 0.0, 0.0, 0.0);
        }
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD,
                hitPos.x, hitPos.y, hitPos.z, 8, 0.15, 0.15, 0.15, 0.02);
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8f, 1.6f);
    }

    /** 这三把枪每发都带尾迹喵 */
    private static boolean alwaysTracer(ItemStack stack) {
        Identifier model = stack.get(net.minecraft.core.component.DataComponents.ITEM_MODEL);
        if (model == null) return true;
        String path = model.getPath();
        return path.startsWith("sniper_rifle_3d")
                || path.startsWith("shotgun_3d")
                || path.startsWith("grenade_launcher_3d");
    }

    /** 枪械类型：物品没设过就按原有特性推断喵（激光/榴弹/电磁喵） */
    public static int gunType(ItemStack stack) {
        if (ItemStats.hasBase(stack, "lmg_type")) {
            return ItemStats.effectiveInt(stack, "lmg_type");
        }
        if (isLauncher(stack)) return 2;
        double bs = ItemStats.effective(stack, "lmg_bspeed");
        var model = stack.get(DataComponents.ITEM_MODEL);
        String path = model == null ? "" : model.getPath();
        if (path.contains("laser") || path.contains("beam")) return 1;   // 激光步枪喵
        if (bs >= 800.0) return 1;                       // 超高速也算激光喵
        if (path.contains("grenade_launcher")) return 4;  // 榴弹
        if (path.contains("railgun") || path.contains("kinetic")) return 5;  // 电磁动能
        return 0;
    }
    /** 是不是榴弹发射器喵 */
    public static boolean isLauncher(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().getBoolean("aam_launcher").orElse(false);
    }

    /** 给弹道加随机偏移（±spreadDeg 度喵） */
    private static Vec3 applySpread(Vec3 dir, double spreadDeg, net.minecraft.util.RandomSource random) {
        double yawOff = (random.nextDouble() * 2.0 - 1.0) * spreadDeg;
        double pitchOff = (random.nextDouble() * 2.0 - 1.0) * spreadDeg;

        Vec3 up = new Vec3(0.0, 1.0, 0.0);
        Vec3 right = dir.cross(up);
        if (right.lengthSqr() < 1.0E-6) right = new Vec3(1.0, 0.0, 0.0);
        right = right.normalize();
        Vec3 realUp = right.cross(dir).normalize();

        double ty = Math.tan(Math.toRadians(yawOff));
        double tp = Math.tan(Math.toRadians(pitchOff));
        return dir.add(right.scale(ty)).add(realUp.scale(tp)).normalize();
    }
}
