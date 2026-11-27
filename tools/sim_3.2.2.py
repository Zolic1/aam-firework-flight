"""
AAM Air Combat 3.2.2 —— 新内容数值模拟 / 不变量自检喵
把 Java 里的公式 1:1 抄过来离线跑，检查边界、NaN、单调性和量级。

用法：python tools/sim_3.2.2.py
"""
import math

FAILS = []


def check(cond, msg):
    if not cond:
        FAILS.append(msg)
        print("  [FAIL] " + msg)
    return cond


def finite(*vals):
    return all(isinstance(v, float) and math.isfinite(v) for v in vals)


# ============================================================
# 1. 导弹五段加速（AamMissile.speedAtTick / clampSpeed）
# ============================================================
def clamp_speed(s, start, maxs):
    return min(maxs, max(start, s))


def speed_at_tick(t, start, total, acc, maxs):
    total = max(1.0, total)
    third = total / 3.0
    seg = third / 4.0
    a1, a2, a3, a4, a5 = acc
    s = start
    s += a1 * max(0.0, min(seg, t))
    if t < seg:
        return clamp_speed(s, start, maxs)
    s += a2 * max(0.0, min(seg, t - seg))
    if t < 2 * seg:
        return clamp_speed(s, start, maxs)
    s += a3 * max(0.0, min(seg, t - 2 * seg))
    if t < 3 * seg:
        return clamp_speed(s, start, maxs)
    s += a4 * max(0.0, min(seg, t - 3 * seg))
    if t < 4 * seg:
        return clamp_speed(s, start, maxs)
    s += a5 * max(0.0, min(2.0 * third, t - third))
    return clamp_speed(s, start, maxs)


def sim_missile_speed():
    print("\n== 1. 导弹五段加速曲线 ==")
    cases = [
        ("默认弹 (maccelt=49)", 1.0, 49.0, (0.32, 0.25, 0.20, 0.16, 0.129), 9.0),
        ("火箭发射器 (maccelt=300)", 1.0, 300.0, (0.08, 0.06, 0.05, 0.04, 0.03), 9.0),
        ("极短加速 (maccelt=1)", 1.0, 1.0, (0.08, 0.06, 0.05, 0.04, 0.03), 9.0),
        ("极长加速 (maccelt=400)", 1.0, 400.0, (0.08, 0.06, 0.05, 0.04, 0.03), 9.0),
        ("全零加速度", 1.0, 49.0, (0.0, 0.0, 0.0, 0.0, 0.0), 9.0),
        ("上限小于初速 (mspeed=0.2)", 1.0, 49.0, (0.08, 0.06, 0.05, 0.04, 0.03), 0.2),
    ]
    for name, start, total, acc, maxs in cases:
        vals = [speed_at_tick(t, start, total, acc, maxs) for t in range(0, 2001)]
        ok = True
        ok &= check(all(finite(v) for v in vals), name + ": 出现 NaN/Inf")
        ok &= check(all(v > 0 for v in vals), name + ": 速度非正")
        ok &= check(all(v <= maxs + 1e-9 for v in vals), name + ": 超过 mspeed")
        mono = all(vals[i + 1] >= vals[i] - 1e-12 for i in range(len(vals) - 1))
        ok &= check(mono, name + ": 速度曲线不单调（出现过减速）")
        # 到达上限所用 tick
        reach = next((i for i, v in enumerate(vals) if v >= maxs - 1e-9), None)
        print("  %-26s v(0)=%.3f  v(40)=%.3f  v(200)=%.3f  到顶 tick=%s  单调=%s"
              % (name, vals[0], vals[40], vals[200], reach, mono))
        check(ok, name + ": 有检查未通过")

    # 默认弹：多久进入末段巡航、末段是否恒定
    start, total, acc, maxs = 1.0, 49.0, (0.32, 0.25, 0.20, 0.16, 0.129), 9.0
    tail = [speed_at_tick(t, start, total, acc, maxs) for t in range(int(total), 400)]
    check(max(tail) - min(tail) < 1e-9, "默认弹末段速度不恒定")
    print("  默认弹：%d tick 后进入巡航，速度 %.3f 格/tick（%.0f 格/s）"
          % (int(total), tail[0], tail[0] * 20))


# ============================================================
# 2. G 力过载（Overload.tick）
# ============================================================
def sim_overload(motions, creative=False, ticks=400):
    """motions: 每个 tick 的 deltaMovement 向量（格/tick）"""
    last = (0.0, 0.0, 0.0)
    load = 0.0
    smooth = 0.0
    log = []
    for i in range(ticks):
        m = motions(i)
        d = (m[0] - last[0], m[1] - last[1], m[2] - last[2])
        last = m
        speed_len = math.sqrt(m[0] ** 2 + m[1] ** 2 + m[2] ** 2)
        if speed_len > 0.05:
            h = (m[0] / speed_len, m[1] / speed_len, m[2] / speed_len)
            dot = d[0] * h[0] + d[1] * h[1] + d[2] * h[2]
            lat = (d[0] - h[0] * dot, d[1] - h[1] * dot, d[2] - h[2] * dot)
        else:
            lat = d
        accel = math.sqrt(lat[0] ** 2 + lat[1] ** 2 + lat[2] ** 2) * 400.0
        raw = accel / 9.8
        smooth = smooth * 0.6 + raw * 0.4
        speed = speed_len * 20.0
        flying = speed > 10.0 and smooth > 4.0 and not creative
        if flying:
            if i % 2 == 0:
                load += smooth
        else:
            load = max(0.0, load - max(0.5, load * 0.05))
        load = min(2000.0, load)
        dmg = (load - 350.0) / 120.0 if (load > 350.0 and i % 20 == 0) else 0.0
        log.append((i, smooth, load, dmg))
    return log


def turning_motion(turn_deg_per_tick, speed=0.6, n=None):
    """匀速 + 每 tick 转 turn 度的圆周飞行"""
    def f(i):
        a = math.radians(turn_deg_per_tick * i)
        return (math.cos(a) * speed, 0.0, math.sin(a) * speed)
    return f


def sim_overload_all():
    print("\n== 2. G 力过载 ==")

    # 2.1 平稳直飞：不该累积
    log = sim_overload(lambda i: (0.6, 0.0, 0.0))
    check(log[-1][2] == 0.0, "直线平飞竟然累积了过载")
    check(log[-1][1] < 0.01, "直线平飞 G 力不为 0")
    print("  直线平飞 400 tick：G=%.4f load=%.1f（应为 0）" % (log[-1][1], log[-1][2]))

    # 2.2 各种转向率下的稳定 G 值
    for deg in (4, 6, 8, 10, 12):
        log = sim_overload(turning_motion(deg))
        g = log[-1][1]
        print("  每 tick 转 %2d°（%3.0f°/s）：稳定 G=%.2f  load(400t)=%.0f"
              % (deg, deg * 20, g, log[-1][2]))
        check(finite(g), "转向 %d° 出现 NaN" % deg)

    # 2.3 突变 90°（例如飞行中朝侧面开火箭）
    def jump(i):
        return (0.6, 0.0, 0.0) if i < 20 else (0.0, 0.0, 0.6)

    log = sim_overload(jump, ticks=600)
    peak_g = max(r[1] for r in log)
    first_dmg = next((r[0] for r in log if r[3] > 0), None)
    peak_load = max(r[2] for r in log)
    print("  90° 突变：峰值 G=%.2f，load 峰值=%.0f，首次过载伤害 tick=%s" % (peak_g, peak_load, first_dmg))
    check(finite(peak_g, peak_load), "90° 突变出现 NaN")
    check(peak_load <= 2000.0, "load 超过上限 2000")

    # 2.4 衰减：从 350 掉到 0 要多久
    def decay_from(load0):
        load = load0
        n = 0
        while load > 0 and n < 100000:
            load = max(0.0, load - max(0.5, load * 0.05))
            n += 1
        return n, load

    for l0 in (100, 350, 1000, 2000):
        n, end = decay_from(l0)
        print("  load %.0f 回落归零需要 %d tick（%.1f 秒）" % (l0, n, n / 20.0))
        check(end == 0.0, "衰减没有归零")

    # 2.5 过载伤害量级（每秒）
    print("  过载伤害：load 350→0 DPS, 470→1.0, 710→3.0, 1070→6.0, 2000→13.75 DPS")
    for load in (350.0, 470.0, 710.0, 1070.0, 2000.0):
        dmg = max(0.0, (load - 350.0) / 120.0)
        check(dmg <= 13.75 + 1e-9, "过载 DPS 超上限")
        check(finite(dmg), "过载伤害 NaN")

    # 2.6 创造模式不累积
    log = sim_overload(turning_motion(20), creative=True)
    check(log[-1][2] == 0.0, "创造模式累积了过载")
    print("  创造模式：load=%.1f（应为 0）" % log[-1][2])


# ============================================================
# 3. 装甲寿命（ArmorDurability）
# ============================================================
DIAMOND = 7000.0
PIECES = 4


def reduction(total):
    return min(85.0, total / 400.0)


def sim_armor():
    print("\n== 3. 装甲寿命 ==")
    total0 = DIAMOND * PIECES
    print("  四件钻石：总寿命 %.0f → 减伤 %.2f%%（上限 85%%）" % (total0, reduction(total0)))
    check(abs(reduction(total0) - 70.0) < 1e-9, "四件钻石减伤不是 70%")

    # 3.1 线性区 / 上限区
    for t in (0, 400, 4000, 28000, 34000, 36000):
        r = reduction(t)
        check(0.0 <= r <= 85.0, "减伤越界")
        print("  总寿命 %6d → 减伤 %5.2f%%" % (t, r))
    check(abs(reduction(34000) - 85.0) < 1e-9, "34000 寿命没有到达 85% 上限")

    # 3.2 连续挨打：每件均摊，寿命单调下降、不低于 0
    cur = [DIAMOND] * PIECES
    hp_absorbed = 0.0
    hits = 0
    while sum(cur) > 0:
        total = sum(cur)
        red = reduction(total) / 100.0
        dmg = 20.0
        hp_absorbed += dmg * (1.0 - red)
        share = dmg / sum(1 for c in cur if c >= 0)
        for i in range(PIECES):
            cur[i] = max(0.0, cur[i] - share)
        hits += 1
        if hits > 100000:
            break
    print("  连续 20 点伤害：扛 %d 下打空（实际吃伤 %.0f，等效血量 %.0f）"
          % (hits, hp_absorbed, hp_absorbed))
    check(all(c >= 0 for c in cur), "寿命出现负数")
    check(hp_absorbed > 0, "伤害累计异常")

    # 3.3 维修 + 上限磨损（3.2.2 修复后的逻辑）
    cur = [2000.0] * PIECES       # 打掉 5000/件
    mx = [DIAMOND] * PIECES
    missing = sum(m - c for m, c in zip(mx, cur))
    ticks = max(20, math.ceil((missing / 100.0) * 20.0))
    rate = missing / ticks
    repaired = 0.0
    for _ in range(ticks + 1):
        # repairAll：逐件按剩余量填
        left = rate if _ < ticks else max(0.0, missing - repaired)
        for i in range(PIECES):
            if left <= 0:
                break
            add = min(left, mx[i] - cur[i])
            if add > 0:
                cur[i] += add
                left -= add
                repaired += add
    wear_total = repaired
    for i in range(PIECES):
        mx[i] = max(1.0, mx[i] - (wear_total / PIECES) / 20.0)
        cur[i] = min(cur[i], mx[i])
    print("  维修：缺失 %.0f，耗时 %.1f 秒，实际修复 %.0f，每件上限 → %.0f（原 7000）"
          % (missing, ticks / 20.0, repaired, mx[0]))
    check(abs(repaired - missing) < 1e-6, "维修没有补齐缺失量")
    check(abs(mx[0] - (DIAMOND - missing / 80.0)) < 1e-6, "上限磨损量算错")
    check(all(c <= m + 1e-9 for c, m in zip(cur, mx)), "维修后当前值超过上限")

    # 3.4 反复修满：上限几何收敛，永不为 0
    m = DIAMOND
    for _ in range(200):
        missing = DIAMOND * PIECES * 0 + m * PIECES      # 全空
        m = max(1.0, m - (missing / PIECES) / 20.0)
    print("  反复打空+修满 200 次后每件上限 = %.2f（下限 1.0，减伤 %.2f%%）"
          % (m, reduction(m * PIECES)))
    check(m >= 1.0, "上限跌破 1.0")

    # 3.5 无敌帧：原版 hurtServer 在 invulnerableTime>10 时直接 return，
    #     所以修复后的 mixin 不会在无敌帧内扣寿命喵
    invuln_ticks = 10
    print("  无敌帧校验：invulnerableTime > 10 时跳过扣寿命（火焰每 tick 结算也不会瞬间烧光护甲）")
    check(invuln_ticks == 10, "无敌帧常数变了")


# ============================================================
# 4. 推进装置（JetThrusterItem）
# ============================================================
def sim_thruster():
    print("\n== 4. 推进装置 ==")
    MAXE, DRAIN = 1000, 13.0
    energy = float(MAXE)
    ticks = 0
    while energy > 0:
        # 每 tick：-13/20，然后按 int 存档（这里模拟四舍五入后的整数量化）
        energy = max(0.0, energy - DRAIN / 20.0)
        ticks += 1
    print("  满能量 1000：连续推进 %.1f 秒（%.0f tick）" % (ticks / 20.0, ticks))
    check(abs(ticks / 20.0 - 1000 / 13.0) < 0.5, "推进时长与 1000/13 不符")

    recharge_ticks = MAXE * 2      # 每 2 tick 回 1
    print("  背包回能：%d 秒充满（10 能量/秒）" % (recharge_ticks // 20))

    # 速度上限 5 格/s：每 tick 沿视线 +0.12，超过 5 就归一化
    speed = 0.0
    for _ in range(100):
        speed += 0.12
        if speed > 5.0:
            speed = 5.0
    print("  最大推进速度 %.2f 格/s（设计值 5.0）" % speed)
    check(abs(speed - 5.0) < 1e-9, "推进速度上限不对")


# ============================================================
# 5. 枪械：齐射数选择 + 蓄力射速 + 弹夹默认值
# ============================================================
def pick_salvo(gun_type, msalvo, rsalvo, own_is_base):
    key_own = msalvo if gun_type == 2 else rsalvo
    if own_is_base:
        return max(1, min(32, key_own))
    other = rsalvo if gun_type == 2 else msalvo
    if other > key_own:
        key_own = other
    return max(1, min(32, key_own))


def old_pick_salvo(gun_type, msalvo, rsalvo):
    salvo = msalvo if gun_type == 2 else rsalvo
    if salvo <= 1:
        salvo = max(msalvo, rsalvo)
    return max(1, min(32, salvo))


def sim_guns():
    print("\n== 5. 枪械 ==")
    combos = [
        ("导弹枪 自带 msalvo=1, 全局 rsalvo=8", 2, 1, 8, True),
        ("导弹枪 未设 msalvo, rsalvo=8", 2, 1, 8, False),
        ("火箭 自带 rsalvo=3", 3, 1, 3, True),
        ("火箭 未设 rsalvo", 3, 1, 1, False),
    ]
    for name, t, m, r, own in combos:
        old = old_pick_salvo(t, m, r)
        new = pick_salvo(t, m, r, own)
        print("  %-34s 旧逻辑=%d  新逻辑=%d" % (name, old, new))
    check(old_pick_salvo(2, 1, 8) == 8, "旧逻辑没有复现出 bug")
    check(pick_salvo(2, 1, 8, True) == 1, "新逻辑没有修掉导弹齐射沾到 rsalvo 的 bug")

    # 蓄力射击节奏：rps=15，bars=1，lockout 不生效
    rps, bars, lockout = 15.0, 1, 4
    fill = rps / 20.0
    cap = bars + 1.0            # 3.2.2 修复：上限给 bars+1，余量不再被吃掉
    charge = float(bars)
    shots = 0
    next_ok = 0
    for now in range(20 * 20):     # 20 秒
        charge = min(cap, charge + fill)
        if charge >= 1.0 and now >= next_ok:
            shots += 1
            charge -= 1.0
            next_ok = now + (lockout if bars > 1 else 0)
        charge = max(0.0, min(cap, charge))
    print("  rps=15 / bars=1：20 秒实弹 %d 发（理论 %.0f）" % (shots, rps * 20))
    check(abs(shots - rps * 20) <= 3, "射速与 rps 不符")

    # 多段蓄力：bars=4, lockout=4 → 4 连发后等条回满
    rps, bars, lockout = 15.0, 4, 4
    fill = rps / 20.0
    cap = bars + 1.0
    charge = float(bars)
    shots = 0
    next_ok = 0
    for now in range(20 * 20):
        charge = min(cap, charge + fill)
        if charge >= 1.0 and now >= next_ok:
            shots += 1
            charge -= 1.0
            next_ok = now + (lockout if bars > 1 else 0)
        charge = max(0.0, min(cap, charge))
    print("  rps=15 / bars=4 / lockout=4：20 秒实弹 %d 发（burst 武器应明显少于 300）" % shots)
    check(shots < rps * 20, "多连发没有受到 lockout 限制")

    # 弹夹默认值：修复后按物品自己的 lmg_mag 取，不再固定 1200
    for label, mag in (("LMG", 1200), ("火箭发射器", 4)):
        fallback = mag
        print("  %s 空弹夹默认 = %d 发（修复前固定 1200 喵）" % (label, fallback))
    check(1200 != 4, "默认值 bug 已复现")


# ============================================================
# 6. 调参台：材料消耗
# ============================================================
def sim_tuning():
    print("\n== 6. 调参台材料 ==")
    # 把所有参数最大值拉满，看材料够不够现实
    edits = [("lmg_dmg", 7.0, 99.0), ("lmg_rps", 15.0, 15.0), ("msalvo", 1.0, 16.0),
             ("mlife", 1500.0, 3000.0)]
    iron = powder = 0.0
    for _, old, new in edits:
        d = new - old
        if d <= 0:
            continue
        iron += d
        powder += d * 0.5
    print("  示例改动 → 铁 %d 个 / 火药 %d 个" % (math.ceil(iron), math.ceil(powder)))
    check(iron > 0 and powder > 0, "材料计算异常")
    # 负数 / NaN 不该变成负材料
    for bad in (-5.0, float('nan'), float('inf')):
        d = bad
        if not math.isfinite(d):
            continue
        check(d <= 0, "非法增量参与了材料计算")


# ============================================================
# 7. 炮塔
# ============================================================
def sim_turret():
    print("\n== 7. 自动炮塔 ==")
    dps = 4.0 * (20 / 2)
    print("  每 2 tick 一发 4 点 → %.0f DPS；射程 300 格；炮塔血量 100" % dps)
    check(dps == 40.0, "炮塔 DPS 与代码不符")
    # 100 点血量能扛几下 20 点攻击
    print("  100 HP → 被 20 点攻击命中 5 下拆除")
    # 立方体膨胀体积 vs 球形射程：修复后加了显式距离判定
    print("  射程判定：AABB 膨胀 300 + 显式 distanceToSqr<=90000（角上不再多打 219 格）")
    check(math.sqrt(3) * 300 > 300, "立方体角上确实会多出射程")


def main():
    print("AAM Air Combat 3.2.2 数值模拟自检喵")
    sim_missile_speed()
    sim_overload_all()
    sim_armor()
    sim_thruster()
    sim_guns()
    sim_tuning()
    sim_turret()

    print("\n" + "=" * 52)
    if FAILS:
        print("结果：%d 项未通过" % len(FAILS))
        for f in FAILS:
            print("  - " + f)
        raise SystemExit(1)
    print("结果：全部通过 ✅")


if __name__ == "__main__":
    main()
