package dev.aam.flight.turret;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/** 炮塔放置器喵 */
public class TurretSpawnerItem extends Item {

    public TurretSpawnerItem(Properties props) {
        super(props);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        if (level.isClientSide() || !(level instanceof ServerLevel server)) {
            return InteractionResult.SUCCESS;
        }
        BlockPos pos = ctx.getClickedPos().above();
        var turret = new AutoTurret(dev.aam.flight.ModEntities.AUTO_TURRET, server);
        turret.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        turret.setYRot(ctx.getPlayer() != null ? ctx.getPlayer().getYRot() : 0.0f);
        if (ctx.getPlayer() != null) turret.setOwner(ctx.getPlayer());
        server.addFreshEntity(turret);
        if (ctx.getPlayer() != null) {
            ctx.getPlayer().displayClientMessage(
                    Component.literal("§a[炮塔] 已部署喵：300 格内自动开火喵"), true);
            if (!ctx.getPlayer().isCreative()) ctx.getItemInHand().shrink(1);
        }
        return InteractionResult.SUCCESS;
    }
}
