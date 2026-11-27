package dev.aam.flight.bench;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** 调参工作台方块实体喵：0=待调物品，1=铁锭，2=火药喵 */
public class TuningBenchBlockEntity extends BlockEntity {

    public static final int SLOT_GUN = 0;
    public static final int SLOT_IRON = 1;
    public static final int SLOT_POWDER = 2;

    private final SimpleContainer container = new SimpleContainer(3) {
        @Override
        public void setChanged() {
            super.setChanged();
            TuningBenchBlockEntity.this.setChanged();
        }
    };

    public TuningBenchBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.TUNING_BE, pos, state);
    }

    public Container container() {
        return container;
    }

    public ItemStack stack() {
        return container.getItem(SLOT_GUN);
    }

    public ItemStack iron() {
        return container.getItem(SLOT_IRON);
    }

    public ItemStack powder() {
        return container.getItem(SLOT_POWDER);
    }

    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        for (int i = 0; i < 3; i++) {
            ItemStack st = container.getItem(i);
            if (!st.isEmpty()) out.store("S" + i, ItemStack.CODEC, st);
        }
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        for (int i = 0; i < 3; i++) {
            final int slot = i;
            in.read("S" + i, ItemStack.CODEC).ifPresent(st -> container.setItem(slot, st));
        }
    }

    public Component title() {
        return Component.translatable("block.aamflight.tuning_bench");
    }
}
