package smoke;

import com.google.common.eventbus.Subscribe;
import net.fabricmc.api.ModInitializer;
import net.minecraft.Block;
import net.minecraft.CraftingManager;
import net.minecraft.CreativeTabs;
import net.minecraft.EntityItem;
import net.minecraft.EntityList;
import net.minecraft.Item;
import net.minecraft.ItemStack;
import net.minecraft.Packet;
import net.minecraft.Packet97MultiBlockChange;
import net.minecraft.World;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.LifecyclePhase;
import net.xiaoyu233.fml.api.block.IBlock;
import net.xiaoyu233.fml.api.item.IItem;
import net.xiaoyu233.fml.api.item.IItemStack;
import net.xiaoyu233.fml.relaunch.ModEntrypoints;
import net.xiaoyu233.fml.reload.event.*;
import net.xiaoyu233.fml.reload.utils.EntityUtil;
import org.moddedmite.fishloader.builtin.mite.api.LanguageReloadListener;

import java.util.Arrays;
import java.util.List;
import java.util.HashMap;
import java.util.Set;
import java.util.stream.Collectors;

/** A second mod exercises the real bus while the normal lifecycle fixture runs alongside it. */
public final class RegistrationSmoke implements ModInitializer, Runnable {
    private static int customCalls;
    private static int runtimeCalls;

    public static final class Target {
        public static void main(String[] args) throws Exception {
            LifecycleProbe.checkPhase(LifecyclePhase.READY);
            var bus = MITEEvents.MITE_EVENT_BUS;
            var early = new RegistrationProbe();
            var entities = new EntityListener();
            bus.register(early);
            bus.register(entities);
            RecipeProbe.verify();
            LegacyApiProbe.verify();
            CraftingManager.getInstance();
            if (EntityList.getClassFromID(201) != ProbeItem.class || !"probe".equals(EntityUtil.getNamespace(ProbeItem.class))) {
                throw new AssertionError("Missing entity mapping");
            }
            early.checkPreload(true);
            early.checkGameEvents(true);
            bus.unregister(early);
            bus.unregister(entities);
            checkApi();

            var late = new RegistrationProbe();
            bus.register(late);
            for (int i = 0; i < 2; i++) FishLoader.invokeEntrypoints("probe_registry", Runnable.class, Runnable::run);
            if (customCalls != 2) throw new AssertionError("Custom entrypoint was guarded");
            late.checkGameEvents(false);
            bus.unregister(late);

            try {
                ModEntrypoints.initializeServer();
                throw new AssertionError("Failed subscribers did not stop initialization");
            } catch (RuntimeException failure) {
                checkFailure(failure);
            }
            LifecycleProbe.checkPhase(LifecyclePhase.FAILED);
            LifecycleProbe.expectRejected(ModEntrypoints::initializeServer);
            LifecycleProbe.checkCalls(List.of("create", "reload", "main"));
            if (runtimeCalls != 1) throw new AssertionError("Missing runtime delivery");
            RegistrationDispatcher.post(new AchievementRegistryEvent());
        }
    }

    public static final class ProbeItem extends EntityItem {
        public ProbeItem(World world) { super(world); }
    }

    public static final class EntityListener {
        @Subscribe
        public void register(EntityRegisterEvent event) {
            event.register(ProbeItem.class, "probe", "ProbeItem", 201);
            try {
                event.register(ProbeItem.class, "other", "Duplicate", 202, 1, 2);
                throw new AssertionError("Duplicate entity accepted");
            } catch (IllegalArgumentException expected) {
                if (!expected.getMessage().contains("probe and other")) throw expected;
            }
        }
    }

    private static void checkApi() throws Exception {
        // This fixture exits immediately after the checks. No game or world uses these objects.
        Block block = Block.stone;
        new BlockRegistryEvent().registerBlock("probe", "stone_texture", "stone_key", block);
        var texture = Block.class.getDeclaredField("textureName");
        texture.setAccessible(true);
        if (!"tile.stone_key".equals(block.getUnlocalizedName()) || !"stone_texture".equals(texture.get(block))
                || !"probe".equals(((IBlock) block).getNamespace())) throw new AssertionError("Block parameters");

        Item item = Item.stick;
        var result = new ItemRegistryEvent().register("probe", "stick_texture", "stick_key", item, CreativeTabs.tabMisc);
        var icon = Item.class.getDeclaredField("iconString");
        icon.setAccessible(true);
        if (result != item || !"item.stick_key".equals(item.getUnlocalizedName())
                || !"stick_texture".equals(icon.get(item)) || item.getCreativeTab() != CreativeTabs.tabMisc
                || !"probe".equals(((IItem) item).getNamespace())) throw new AssertionError("Item parameters");
        if (!"probe".equals(IItemStack.class.cast(new ItemStack(block)).getNamespace())
                || !"probe".equals(IItemStack.class.cast(new ItemStack(item)).getNamespace())) {
            throw new AssertionError("Stack namespace does not match its registered block or item");
        }
    }

    @Override
    public void run() {
        customCalls++;
    }

    @Override
    public void onInitialize() {
        LifecycleProbe.checkPhase(LifecyclePhase.MAIN);
        MITEEvents.MITE_EVENT_BUS.register(this);
        try {
            // Trigger the game's real Packet.<clinit> registration hook.
            if (Packet.packetIdToClassMap == null) throw new AssertionError("Packet registry unavailable");
        } finally {
            MITEEvents.MITE_EVENT_BUS.unregister(this);
        }
    }

    @Subscribe
    public void first(PacketRegisterEvent event) {
        RegistrationDispatcher.post(new BlockRegistryEvent());
        FishLoader.invokeEntrypoints("languageReload", LanguageReloadListener.class,
                listener -> listener.reload(new HashMap<>(), "probe"));
        throw new IllegalArgumentException("first");
    }

    @Subscribe
    public void second(PacketRegisterEvent event) {
        event.register(0, true, true, Packet97MultiBlockChange.class);
    }

    @Subscribe
    public void nested(BlockRegistryEvent event) {
        throw new IllegalStateException("nested");
    }

    @Subscribe
    public void runtime(LanguageResourceReloadEvent event) {
        runtimeCalls++;
        throw new IllegalStateException("expected runtime probe failure");
    }

    private static void checkFailure(RuntimeException failure) {
        if (!(failure.getCause() instanceof ExceptionInInitializerError init)) throw new AssertionError(failure);
        Throwable batch = init.getCause();
        if (!failure.getMessage().contains("fishloader_registration_probe") || batch == null
                || batch.getSuppressed().length != 3) throw new AssertionError("Incorrect failure batch", failure);
        var methods = Arrays.stream(batch.getSuppressed()).map(error -> {
            String method = error.getCause().getMessage();
            if (method.contains("Packet97MultiBlockChange with ID 0")
                    && error.getCause().getCause() instanceof IllegalArgumentException) method = "second";
            String event = "nested".equals(method) ? "BlockRegistryEvent" : "PacketRegisterEvent";
            if (!error.getMessage().equals(event + " in smoke.RegistrationSmoke." + method
                    + " (mod fishloader_registration_probe) during MAIN")) throw new AssertionError("Missing context", error);
            return method;
        }).collect(Collectors.toSet());
        if (!methods.equals(Set.of("first", "second", "nested"))) throw new AssertionError(methods);
    }
}
