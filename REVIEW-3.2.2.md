# 3.2.2 代码审查与数值模拟报告

审查对象：`21f6a39`（3.2.2 gear update）之后的工作区，重点是新加的
`Overload`、`armor/`、`thruster/`、`turret/`、`OverloadPayload`、`LivingEntityMixin`，
以及 `LmgGun` / `AamMissile` / `TuningScreen` / `AamFlightMod` 的改动。

模拟脚本：`tools/sim_3.2.2.py`（把 Java 公式原样抄成 Python 离线跑，检查边界、NaN、单调性、量级）。

## 一、已修复的问题

| # | 位置 | 问题 | 后果 |
|---|---|---|---|
| 1 | `ArmorDurability.rebuildLore` | 直接 `set(LORE, 单行)` | 每秒把护甲上其它 lore（附魔说明、其它模组文本）全清掉 |
| 2 | `GuiMixin.armorHud` | HUD 调用 `current()/max()`，内部 `ensure()` 会写组件 | 客户端每帧改物品组件，寿命条闪烁、可能和服务端不同步 |
| 3 | `LivingEntityMixin` | 在 `hurtServer` HEAD 无条件下扣寿命 | 无敌帧内（火、岩浆每 tick 结算）也会一直掉寿命，护甲几秒烧光 |
| 4 | `ArmorRepairKit.tick` | 结束时再修一次「全部缺失量」，`done≈0` | 维修损耗上限的机制完全不生效（上限永不下降） |
| 5 | `LmgGun.getMag` | 无 NBT 时返回全局 `lmgMagazine`（1200） | 火箭发射器（4 发弹夹）开局 1200 发 |
| 6 | `LmgGun` 齐射数 | `if (salvo<=1) salvo = max(msalvo, rsalvo)` | 导弹枪自带 `msalvo=1` 时会被火箭的 `rsalvo=8` 顶掉，一次打 8 发 |
| 7 | `LmgGun` 蓄力条 | `charge` 上限 clamp 到 `bars` | 余量被吃掉：`rps=15` 实测只有 10 发/秒 |
| 8 | `TuningScreen.save` | 把屏幕上所有可见参数都当改动提交 | 每次保存都把 `att` 叠加值固化成 base，效果越存越强 |
| 9 | `AamFlightMod` 收包 | 校验改成 `±1e9`，丢了 `opt.clamp` | `lmg_pellets`/`lmg_bars` 可被刷到天文数字 → 服务端卡死 / HUD 构造巨型字符串 |
| 10 | `AamMissile` 五段默认值 | 默认五段合计只到 2.43 格/tick | 默认导弹从 180 格/s 掉到 49 格/s（相对 2.x 的性能回归） |
| 11 | `AamMissile.speedAtTick` | V 段只占 1/3 时间 | `maccelt`（加速时间）与实际到顶时间不符 |
| 12 | `AamMissile` 高度上限 | `max(0, ceiling-y)` | 已经超过上限时永远无法下降 |
| 13 | `Overload` 衰减 | `load/60` | 声明「3 秒归零」，实测 350→0 要 10.3 秒 |
| 14 | `Overload` | `STATES` 从不清理 | 玩家 UUID 常驻内存 |
| 15 | `AutoTurret.findTarget` | 只判 `Mob || Player` | 牛、村民、玩家宠物都会被突突；AABB 膨胀导致角上多出 219 格射程 |

## 二、模拟结果（`tools/sim_3.2.2.py`，全部通过）

### 导弹五段加速
- 默认弹：`v(0)=1.000 → v(40)=7.851 → 9.000`，**tick 49 到顶**（2.45 s = `maccelt`），之后恒定 180 格/s
- 全零加速度 / `maccelt=1` / `mspeed<mstart` 等边界：速度恒正、无 NaN、单调不回头
- 火箭发射器（`maccelt=300`）：tick 175 到顶

### G 力过载
| 动作 | 稳定 G | load(400 tick) |
|---|---|---|
| 直线平飞 | 0.00 | 0 |
| 每 tick 转 8°（160°/s） | 3.41 | 0（低于阈值） |
| 每 tick 转 10°（200°/s） | 4.25 | 837 → 已过载 |
| 每 tick 转 12°（240°/s） | 5.09 | 1007 |

- 90° 突变只造成瞬时 G=9.8，`load` 峰值 10 —— 单次抖杆不会误伤
- 衰减：load 350 → 0 约 4.5 s，2000 → 0 约 6.2 s（注释已同步为「约 3~6 秒」）
- 过载伤害：350→0 DPS、470→1.0、1070→6.0、2000→13.75（上限）

### 装甲寿命
- 四件钻石 28000 → 减伤 70%；34000 才到 85% 上限
- 连续 20 点伤害能扛 1400 下，等效多出 18193 点血量
- 维修 20000 点：耗时 200 s、每件上限 7000 → 6750（磨损 = 修复量/20，逻辑已生效）
- 上限最低收敛到 1.0，不会变 0 或负数；`cur ≤ max` 恒成立

### 推进装置
- 满能量 1000 → 连续推进 77.0 s（13/s），背包回能 100 s 充满
- 速度上限 5.00 格/s

### 枪械
- `rps=15 / bars=1`：20 秒 301 发（修复前 200 发）
- `bars=4 / lockout=4`：burst 限制仍然有效（100 发）
- 齐射：导弹枪自带 `msalvo=1` 时不再被 `rsalvo=8` 覆盖

### 炮塔
- 4 点 / 2 tick = 40 DPS，射程判定改为球形（≤300 格），100 HP 扛 5 下

## 三、遗留观察（未改动，属设计取舍）

- 炮塔 300 格 + 40 DPS + 无限弹药，强度偏高，是「定点防空」定位；如需平衡可调 `RANGE`/`DAMAGE`
- 装甲减伤与 `invulnerableTime` 重置叠加时，实际等效血量会高于模拟值（原版机制）
- `LmgGun.shoot` 里 `isLauncher` 分支已被 `gunType>=2` 覆盖，属死代码，保留不影响行为
- 服务端仍以 `AamConfig` 全局值兜底，玩家自定 base 过高时靠 `opt.clamp` 收敛
