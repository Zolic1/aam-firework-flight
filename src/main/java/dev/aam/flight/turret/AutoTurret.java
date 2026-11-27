package dev.aam.flight.turret;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/**
 * 自动炮塔喵（加特林喵）：
 *  - 300 格内自动攻击敌对生物与玩家（放置者除外喵）
 *  - 必须有视线（隔墙打不到喵）
 *  - 高射速：每 2 tick 一发喵
 */
public class AutoTurret extends Entity implements net.minecraft.world.entity.projectile.ItemSupplier {

    private static final double RANGE = 300.0;
    private static final float DAMAGE = 4.0f;

    private UUID owner;
    private int scanCooldown = 0;
    private int fireCooldown = 0;
    private LivingEntity target;
    private float hp = 100.0f;   // 炮塔血量喵

    public AutoTurret(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    public void setOwner(Player player) {
        this.owner = player.getUUID();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        in.getString("Owner").ifPresent(s -> {
            try {
                owner = UUID.fromString(s);
            } catch (IllegalArgumentException ignored) {
            }
        });
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        if (owner != null) out.putString("Owner", owner.toString());
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        // 能被任何伤害打掉喵（有血量喵）
        hp -= amount;
        if (hp <= 0.0f) {
            this.discard();
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.GENERIC_EXPLODE.value(),
                    SoundSource.PLAYERS, 0.8f, 1.2f);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION,
                    getX(), getY() + 0.8, getZ(), 6, 0.4, 0.4, 0.4, 0.02);
            return true;
        }
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.GENERIC_HURT,
                SoundSource.PLAYERS, 0.6f, 1.4f);
        return false;
    }

    @Override
    public net.minecraft.world.item.ItemStack getItem() {
        return new net.minecraft.world.item.ItemStack(dev.aam.flight.ModItems.TURRET_DISPLAY);
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public void tick() {
        // 炮塔固定不动喵
        this.setDeltaMovement(0.0, 0.0, 0.0);
        super.tick();
        if (!(level() instanceof ServerLevel level)) return;

        if (--scanCooldown <= 0) {
            scanCooldown = 10;
            target = findTarget(level);
        }
        if (target != null && (!target.isAlive() || target.isRemoved())) target = null;
        if (target == null) return;

        if (--fireCooldown <= 0) {
            fireCooldown = 2;
            shoot(level, target);
        }
    }

    private LivingEntity findTarget(ServerLevel level) {
        Vec3 eye = position().add(0.0, 1.2, 0.0);
        Entity ownerEntity = (owner == null) ? null : level.getEntity(owner);
        java.util.ArrayList<LivingEntity> list = new java.util.ArrayList<>(level.getEntitiesOfClass(LivingEntity.class,
                getBoundingBox().inflate(RANGE),
                e -> e.isAlive() && !e.isSpectator()
                        // 只打敌对生物和玩家，不能把牛和村民也突突了喵
                        && (e instanceof net.minecraft.world.entity.monster.Enemy || e instanceof Player)
                        && (ownerEntity == null || (e != ownerEntity && !e.isAlliedTo(ownerEntity)))
                        && e.distanceToSqr(eye) <= RANGE * RANGE));
        list.sort((a, b) -> Double.compare(a.distanceToSqr(eye), b.distanceToSqr(eye)));
        for (LivingEntity e : list) {
            if (hasLineOfSight(level, eye, e.getEyePosition())) return e;
        }
        return null;
    }

    private boolean hasLineOfSight(ServerLevel level, Vec3 from, Vec3 to) {
        var hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, this));
        return hit.getType() == HitResult.Type.MISS
                || hit.getLocation().distanceToSqr(to) < 1.0;
    }

    private void shoot(ServerLevel level, LivingEntity target) {
        Vec3 from = position().add(0.0, 1.2, 0.0);
        Vec3 dir = target.getEyePosition().subtract(from).normalize();

        target.invulnerableTime = 0;   // 无视无敌帧喵
        target.hurtServer(level, level.damageSources().generic(), DAMAGE);

        for (int i = 0; i < 12; i++) {
            Vec3 p = from.add(dir.scale(i * 0.8));
            level.sendParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 1, 0.0, 0.0, 0.0, 0.0);
        }
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.CROSSBOW_SHOOT,
                SoundSource.PLAYERS, 0.6f, 1.8f);
    }
}
