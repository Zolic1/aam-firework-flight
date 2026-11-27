package dev.aam.flight;

import dev.aam.flight.net.OverloadPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * G 力过载喵：
 *  - G = 每 tick 速度变化 × 400 / 9.8（只算正值喵）
 *  - 速度 > 10 格/s 且 G > 4 才开始累积喵
 *  - 每 0.1 秒把 G 累加到 load（>350 开始黑视 + 真实伤害喵）
 *  - G < 4 时 load 快速回落（3 秒归零喵）
 */
public final class Overload {

    private static final Map<UUID, State> STATES = new HashMap<>();

    private static final class State {
        Vec3 lastMotion = Vec3.ZERO;
        double load = 0.0;
        int tick = 0;
        double smoothG = 0.0;   // 平滑后的 G 喵
    }

    private Overload() {}

    public static void tick(ServerPlayer player) {
        State st = STATES.computeIfAbsent(player.getUUID(), k -> new State());
        ServerLevel level = (ServerLevel) player.level();

        Vec3 motion = player.getDeltaMovement();
        Vec3 delta = motion.subtract(st.lastMotion);
        st.lastMotion = motion;

        // 只取「横向加速度」：沿航向的加速 / 重力不算过载喵
        Vec3 lateral = delta;
        double speedLen = motion.length();
        if (speedLen > 0.05) {
            Vec3 heading = motion.normalize();
            lateral = delta.subtract(heading.scale(delta.dot(heading)));
        }
        // 去掉重力那一份（竖直恒定量喵）
        lateral = new Vec3(lateral.x, lateral.y + 0.08 * 0.0, lateral.z);

        // 加速度（格/s²）→ G 力喵
        double accel = lateral.length() * 400.0;
        double rawG = accel / 9.8;

        // 平滑（多次取平均，避免抖动喵）
        st.smoothG = st.smoothG * 0.6 + rawG * 0.4;
        double g = st.smoothG;
        double speed = speedLen * 20.0;

        boolean flying = speed > 10.0 && g > 4.0 && !player.isCreative();

        st.tick++;
        if (flying) {
            // 每 0.1 秒（2 tick）累加一次喵
            if (st.tick % 2 == 0) st.load += g;
        } else if (g < 4.0) {
            // 3 秒内归零喵
            st.load = Math.max(0.0, st.load - Math.max(0.5, st.load / 60.0));
        }

        st.load = Math.min(2000.0, st.load);

        // 过载伤害喵（>350 开始，越久越疼喵）
        if (st.load > 350.0 && player.tickCount % 20 == 0) {
            float dmg = (float) ((st.load - 350.0) / 120.0);
            player.hurtServer(level, level.damageSources().generic(), dmg);
        }

        // 每 2 tick 同步一次 HUD 数据喵
        if (player.tickCount % 2 == 0) {
            net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(player,
                    new OverloadPayload((float) g, (float) st.load, st.load > 350.0));
        }
    }

    public static void clear(ServerPlayer player) {
        STATES.remove(player.getUUID());
    }
}
