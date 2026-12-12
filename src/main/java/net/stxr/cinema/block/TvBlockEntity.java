package net.stxr.cinema.block;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.stxr.cinema.CinemaMod;

/** Every TV Block has one. Only a screen's anchor (bottom-left block) keeps a {@link ScreenState} that matters. */
public final class TvBlockEntity extends BlockEntity {
	/** Every loaded TV Block, on the integrated server and on the client (check {@link #getLevel()} for which). */
	public static final Set<TvBlockEntity> LOADED = ConcurrentHashMap.newKeySet();

	public final ScreenState state = new ScreenState();

	public TvBlockEntity(BlockPos pos, BlockState blockState) {
		super(CinemaMod.TV_ENTITY, pos, blockState);
	}

	@Override
	public void setLevel(Level level) {
		super.setLevel(level);
		LOADED.add(this);
	}

	@Override
	public void setRemoved() {
		super.setRemoved();
		LOADED.remove(this);
	}

	@Override
	public void clearRemoved() {
		super.clearRemoved();
		LOADED.add(this);
	}

	@Override
	protected void saveAdditional(ValueOutput out) {
		super.saveAdditional(out);
		state.save(out);
	}

	@Override
	protected void loadAdditional(ValueInput in) {
		super.loadAdditional(in);
		state.load(in);
	}

	@Override
	public Packet<ClientGamePacketListener> getUpdatePacket() {
		return ClientboundBlockEntityDataPacket.create(this);
	}

	@Override
	public CompoundTag getUpdateTag(HolderGetter.Provider registries) {
		return saveWithoutMetadata(registries);
	}

	/** Saves the change and sends it to the client. Server thread only. */
	public void changed(boolean sync) {
		setChanged();
		if (sync && level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
	}
}
