package dev.aam.flight;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import dev.aam.flight.enchant.ModEnchantments;
import dev.aam.flight.net.FirePayload;
import dev.aam.flight.net.ReleaseLockPayload;
import dev.aam.flight.net.RadarPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import dev.aam.flight.gun.BulletManager;
import dev.aam.flight.gun.FireState;
import dev.aam.flight.gun.LmgGun;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import dev.aam.flight.score.DamageTracker;
import dev.aam.flight.score.Scoring;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

public class AamFlightMod implements ModInitializer {

    /** 全局目标速度（格/tick）== 1.5 约等于 30 格/s，与满级烟花相同 */
    public static double targetSpeed = 1.5;   // 兼容旧代码，实际用 AamConfig.targetSpeed 喵

    @Override
    public void onInitialize() {
        ModEntities.init();
        ModItems.init();
        dev.aam.flight.bench.ModBlocks.register();   // 调参工作台喵
        ModGameRules.init();   // 注册自定义游戏规则喵

        // SSUDC 做成可选内置数据包（建世界时能在数据包列表里勾选喵）
        net.fabricmc.fabric.api.resource.ResourceManagerHelper.registerBuiltinResourcePack(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("aam-flight", "ssudc"),
                net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("aam-firework-flight").orElseThrow(),
                Component.literal("SSUDC 数据包"),
                net.fabricmc.fabric.api.resource.ResourcePackActivationType.NORMAL);
        // ==================== 调参工作台网络包喵 ====================
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.playS2C()
                .register(dev.aam.flight.net.OverloadPayload.TYPE, dev.aam.flight.net.OverloadPayload.CODEC);
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.playC2S()
                .register(dev.aam.flight.bench.TuneApplyPayload.TYPE, dev.aam.flight.bench.TuneApplyPayload.CODEC);
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.registerGlobalReceiver(
                dev.aam.flight.bench.TuneApplyPayload.TYPE, (payload, context) -> {
                    var player = context.player();
                    if (!(player.containerMenu instanceof dev.aam.flight.bench.TuningMenu menu)) return;
                    ItemStack gun = menu.gun();
                    if (gun.isEmpty()) return;

                    // ==================== 生存消耗（创造免费喵） ====================
                    if (!player.isCreative() && !payload.reset()) {
                        double ironNeed = 0.0;
                        double powderNeed = 0.0;
                        for (int i = 0; i < payload.names().size(); i++) {
                            String name = payload.names().get(i);
                            var opt = AamConfig.option(name);
                            if (opt == null) continue;
                            double target = payload.values().get(i);
                            if (!Double.isFinite(target)) continue;
                            target = opt.clamp(target);     // 按夹紧后的值算材料喵（和实际写入一致喵）
                            double old = dev.aam.flight.item.ItemStats.effective(gun, name);
                            double delta = target - old;
                            if (delta <= 0.0) continue;
                            ironNeed += delta;             // 每 +1 数值 → 1 铁喵
                            powderNeed += delta * 0.5;      // 每 +2 数值 → 1 火药喵
                        }
                        int needIron = (int) Math.ceil(ironNeed);
                        int needPowder = (int) Math.ceil(powderNeed);
                        if (needIron > 0 || needPowder > 0) {
                            if (menu.iron().getCount() < needIron || menu.powder().getCount() < needPowder) {
                                player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                                        "§c材料不足喵：需要铁 " + needIron + " / 火药 " + needPowder), true);
                                return;
                            }
                            menu.iron().shrink(needIron);
                            menu.powder().shrink(needPowder);
                            player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                                    "§a已消耗铁 " + needIron + " / 火药 " + needPowder + " 喵"), true);
                        }
                    }

                    if (payload.reset()) {
                        dev.aam.flight.item.ItemStats.clearAll(gun);
                    } else {
                        for (int i = 0; i < payload.names().size(); i++) {
                            String name = payload.names().get(i);
                            var opt = AamConfig.option(name);
                            if (opt == null) continue;
                            double v = payload.values().get(i);
                            if (!Double.isFinite(v)) continue;
                            // 服务端兜底夹紧：客户端送来的值一律按选项范围收敛喵
                            dev.aam.flight.item.ItemStats.setBase(gun, name, opt.clamp(v));
                        }
                    }
                    dev.aam.flight.item.ItemStats.rebuildLore(gun);
                    menu.refresh();
                });
        dev.aam.flight.config.ConfigStore.load();   // 读取 config/aam-flight.properties 喵
        ModEnchantments.init();
        ServerLifecycleEvents.SERVER_STARTED.register(Scoring::ensureObjective);

        // 轻机枪：右键 → 真子弹射线判定喵
        // 干扰弹：右键投撒喵
        UseItemCallback.EVENT.register((player, world, hand) -> {
            ItemStack flareStack = player.getItemInHand(hand);
            if (!flareStack.is(ModItems.FLARE)) return InteractionResult.PASS;
            if (world.isClientSide()) return InteractionResult.SUCCESS;
            if (player instanceof ServerPlayer sp) {
                Flares.deploy(sp);
                flareStack.shrink(1);
            }
            return InteractionResult.SUCCESS;
        });

        UseItemCallback.EVENT.register((player, world, hand) -> {
            ItemStack stack = player.getItemInHand(hand);
            if (!LmgGun.isGun(world, stack)) return InteractionResult.PASS;

            // 冷却中（射击间隔 / 换弹）→ 直接失败，不放动画不摆手喵
            if (player instanceof ServerPlayer spReload && LmgGun.isReloading(spReload)) {
                return InteractionResult.FAIL;   // 换弹中不能开枪喵
            }

            // 拦截原版弩的蓄力/射击，连发由 tick 里处理喵
            if (world.isClientSide()) return InteractionResult.CONSUME;
            if (player instanceof ServerPlayer sp) {
                FireState.set(sp, true);
            }
            return InteractionResult.CONSUME;
        });
        // 进服自动解锁本模组配方喵
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register(
                (handler, sender, server) -> RecipeUnlock.unlock(handler.getPlayer()));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> dev.aam.flight.config.ConfigStore.save());
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(RuleMirror::tick);
        ServerLivingEntityEvents.AFTER_DAMAGE.register(
                (entity, source, baseDamage, damageTaken, blocked) -> DamageTracker.record(entity, source));
        PayloadTypeRegistry.playC2S().register(ReleaseLockPayload.TYPE, ReleaseLockPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(ReleaseLockPayload.TYPE,
                (payload, ctx) -> LockManager.toggle(ctx.player()));

        // 轻机枪：按住右键喵
        PayloadTypeRegistry.playC2S().register(FirePayload.TYPE, FirePayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(FirePayload.TYPE,
                (payload, ctx) -> FireState.set(ctx.player(), payload.pressed()));

        // 子弹推进喵
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> BulletManager.tickAll());
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(dev.aam.flight.armor.ArmorRepairKit::tick);   // 装甲维修推进喵
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (var p : server.getPlayerList().getPlayers()) dev.aam.flight.Overload.tick(p);
        });
        // 掉线清掉过载状态，别让 map 一直涨喵
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> dev.aam.flight.Overload.clear(handler.getPlayer()));
        PayloadTypeRegistry.playS2C().register(RadarPayload.TYPE, RadarPayload.CODEC);

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            // 统一配置指令喵
            dispatcher.register(dev.aam.flight.config.ConfigCommand.build());

            // 旧指令保留（等价于 /aam speed）喵
            dispatcher.register(Commands.literal("aamspeed")
                    .executes(ctx -> {
                        ctx.getSource().sendSuccess(() ->
                                Component.literal("[AAM] 当前推进目标速度: " + AamConfig.targetSpeed + " 格/tick"), false);
                        return 1;
                    })
                    .then(Commands.argument("value", DoubleArgumentType.doubleArg(0.1, 8.0))
                            .executes(ctx -> {
                                AamConfig.targetSpeed = DoubleArgumentType.getDouble(ctx, "value");
                                final double v = AamConfig.targetSpeed;
                                ctx.getSource().sendSuccess(() ->
                                        Component.literal("[AAM] 推进目标速度已设为 " + v + " 格/tick（约 " + Math.round(v * 20) + " 格/s）"), true);
                                return 1;
                            })));

            // 发射一枚模组版 AAM 导弹（吃当前视线锁定目标喵）
            dispatcher.register(Commands.literal("aamlaunch")
                    .executes(ctx -> {
                        ServerPlayer p = ctx.getSource().getPlayerOrException();
                        ServerLevel level = (ServerLevel) p.level();

                        AamMissile m = new AamMissile(ModEntities.AAM_MISSILE, level);
                        Vec3 look = p.getLookAngle();
                        m.setOwner(p);
                        m.setFromStack(p.getMainHandItem());
                        m.setPos(p.getX(), p.getEyeY() - 0.15, p.getZ());
                        m.setDeltaMovement(look.scale(2.0));
                        level.addFreshEntity(m);

                        ctx.getSource().sendSuccess(() ->
                                Component.literal("[AAM] 已发射导弹喵（追踪视线锁定目标）"), true);
                        return 1;
                    }));
        });
    }
}
