package net.xiaoyu233.fml.reload.event;

import net.minecraft.*;
import net.xiaoyu233.fml.api.block.IBlock;
import net.xiaoyu233.fml.api.item.IItem;

public class ItemRegistryEvent {
    public Item register(String namespace, String resourceLocation, String unlocalizedName, Item item, CreativeTabs tab) {
        setTexture(item, resourceLocation);
        item.setUnlocalizedName(unlocalizedName);
        return register(namespace, item, tab);
    }

    public Item register(String namespace, String resourceLocation, Item item, CreativeTabs tab) {
        return register(namespace, resourceLocation, resourceLocation, item, tab);
    }

    public Item register(String namespace, Item item, CreativeTabs tab) {
        register(namespace, item);
        item.setCreativeTab(tab);
        return item;
    }

    public Item register(String namespace, String resourceLocation, Item item) {
        return register(namespace, resourceLocation, resourceLocation, item);
    }

    public Item register(String namespace, String resourceLocation, String unlocalizedName, Item item) {
        setTexture(item, resourceLocation);
        register(namespace, item);
        item.setUnlocalizedName(unlocalizedName);
        return item;
    }

    public Item register(String namespace, Item item) {
        ((IItem) item).setNamespace(namespace);
        return item;
    }

    private static void setTexture(Item item, String location) {
        IItem extension = (IItem) item;
        extension.setItemTextureName(extension.getTexturePrefix() + location);
    }

    public void registerAnvil(String namespace, String resourceLocation, String unlocalizedName, BlockAnvil blockAnvil) {
        prepareBlock(namespace, resourceLocation, unlocalizedName, blockAnvil);
        finishBlockItem(namespace, blockAnvil, new ItemAnvilBlock(blockAnvil).setUnlocalizedName(unlocalizedName));
    }

    public void registerAnvil(String namespace, String resourceLocation, BlockAnvil blockAnvil) {
        registerAnvil(namespace, resourceLocation, resourceLocation, blockAnvil);
    }

    public void registerAnvil(String namespace, BlockAnvil blockAnvil) {
        ensureNamespace(namespace, blockAnvil);
        finishBlockItem(namespace, blockAnvil, new ItemAnvilBlock(blockAnvil));
    }

    public void registerItemBlock(String namespace, String resourceLocation, String unlocalizedName, Block block) {
        prepareBlock(namespace, resourceLocation, unlocalizedName, block);
        finishBlockItem(namespace, block, new ItemBlock(block).setUnlocalizedName(unlocalizedName));
    }

    public void registerItemBlock(String namespace, String resourceLocation, Block block) {
        registerItemBlock(namespace, resourceLocation, resourceLocation, block);
    }

    public void registerItemBlock(String namespace, Block block) {
        ensureNamespace(namespace, block);
        finishBlockItem(namespace, block, new ItemBlock(block));
    }

    public void registerAnvil(BlockAnvil block, String location) {
        registerLegacyBlockItem(block, location, true);
    }

    public void registerAnvil(BlockAnvil block, String location, int itemId) {
        Item.itemsList[itemId] = registerLegacyBlockItem(block, location, true);
    }

    public void registerItemBlock(Block block, String location) {
        registerLegacyBlockItem(block, location, false);
    }

    public void registerItemBlock(Block block, String location, int itemId) {
        Item.itemsList[itemId] = registerLegacyBlockItem(block, location, false);
    }

    private static Item registerLegacyBlockItem(Block block, String location, boolean anvil) {
        block.setUnlocalizedName(location);
        ((IBlock) block).setBlockTextureName(location);
        Item item = anvil ? new ItemAnvilBlock((BlockAnvil) block) : new ItemBlock(block);
        item.setUnlocalizedName(location);
        item.setMaxStackSize(block.getItemStackLimit());
        return item;
    }

    private static void prepareBlock(String namespace, String location, String name, Block block) {
        block.setUnlocalizedName(name);
        ensureNamespace(namespace, block);
        ((IBlock) block).setBlockTextureName(location);
    }

    private static void ensureNamespace(String namespace, Block block) {
        IBlock extension = (IBlock) block;
        if (!extension.hasNamespaceSet()) extension.setNamespace(namespace);
    }

    private static void finishBlockItem(String namespace, Block block, Item item) {
        ((IItem) item).setNamespace(namespace);
        item.setMaxStackSize(block.getItemStackLimit());
    }
}
