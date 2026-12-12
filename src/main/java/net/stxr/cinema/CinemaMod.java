package net.stxr.cinema;

import java.util.Set;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.stxr.cinema.block.TvBlock;
import net.stxr.cinema.block.TvBlockEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Cinema Mod: the TV Block and its block entity. Everything else (playback, sign-in, the remote, /tv) is in the
 * client package; the mod only loads on the client, so its world side only ever runs in a singleplayer world.
 */
public final class CinemaMod implements ModInitializer {
	public static final String ID = "cinema";
	public static final Logger LOG = LoggerFactory.getLogger("The Cinema Mod");

	public static TvBlock TV_BLOCK;
	public static BlockItem TV_ITEM;
	public static BlockEntityType<TvBlockEntity> TV_ENTITY;

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(ID, path);
	}

	@Override
	public void onInitialize() {
		ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id("tv_block"));
		TV_BLOCK = Registry.register(BuiltInRegistries.BLOCK, blockKey, new TvBlock(BlockBehaviour.Properties.of()
				.setId(blockKey).mapColor(MapColor.COLOR_BLACK).strength(1.2f, 6f).sound(BlockSoundSets.METAL)
				.lightLevel(s -> 0)));
		ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id("tv_block"));
		TV_ITEM = Registry.register(BuiltInRegistries.ITEM, itemKey, new BlockItem(TV_BLOCK, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
		TV_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("tv"), new BlockEntityType<>(TvBlockEntity::new, Set.of(TV_BLOCK)));

		ResourceKey<CreativeModeTab> functional = ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("functional_blocks"));
		CreativeModeTabEvents.modifyOutputEvent(functional).register(out -> out.insertAfter(Items.JUKEBOX, TV_ITEM));
	}
}
