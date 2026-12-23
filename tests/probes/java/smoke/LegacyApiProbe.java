package smoke;

import net.minecraft.CraftingManager;
import net.minecraft.StringTranslate;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.Translations;
import net.xiaoyu233.fml.reload.event.LanguageResourceReloadEvent;
import net.xiaoyu233.fml.reload.event.PacketRegisterEvent;
import net.xiaoyu233.fml.reload.event.PlayerLoggedInEvent;
import net.xiaoyu233.fml.reload.event.SoundsRegisterEvent;
import net.xiaoyu233.fml.reload.event.EntityRegisterEvent;
import net.xiaoyu233.fml.reload.event.RecipeRegistryEvent;
import net.xiaoyu233.fml.reload.transform.StringTranslateAccessor;
import net.xiaoyu233.fml.reload.transform.util.CraftingManagerInvoker;
import net.xiaoyu233.fml.util.Utils;

import java.util.ArrayList;
import java.util.HashMap;

final class LegacyApiProbe {
    static void verify() {
        var loader = LegacyApiProbe.class.getClassLoader();
        for (Class<?> type : new Class<?>[]{Utils.class, Utils.DangerConsumer.class, Translations.class,
                net.xiaoyu233.fml.util.IdUtil.class, CraftingManagerInvoker.class, StringTranslateAccessor.class}) {
            if (type.getClassLoader() != loader) throw new AssertionError(type);
        }
        var packetIds = new ArrayList<Integer>();
        var packets = new PacketRegisterEvent((id, client, server, type) -> packetIds.add(id));
        int first = net.xiaoyu233.fml.util.IdUtil.getNextPacketID();
        packets.register(true, false, Object.class);
        if (!packetIds.equals(java.util.List.of(first + 1))
                || net.xiaoyu233.fml.reload.utils.IdUtil.getNextPacketID() != first + 2) {
            throw new AssertionError("Legacy packet ID sequence split");
        }
        Utils.DangerConsumer<String> supplier = () -> "ok";
        if (!"ok".equals(Utils.safeMake(supplier, "fallback"))) throw new AssertionError("safeMake");
        var login = new PlayerLoggedInEvent(null);
        if (login.getPlayer() != login.player()) throw new AssertionError("player");
        var map = new HashMap<String, String>();
        var reload = new LanguageResourceReloadEvent(map, "probe");
        if (reload.getTranslation() != reload.translation() || !reload.getLanguageKey().equals(reload.languageKey())) {
            throw new AssertionError("language getters");
        }
        Translations.getLanguageMapFor("probe").put("legacy", "value");
        LanguageResourceReloadEvent.post(map, "probe");
        if (!"value".equals(map.get("legacy"))) throw new AssertionError("legacy translation");
        if (!CraftingManagerInvoker.class.isAssignableFrom(CraftingManager.class)
                || !StringTranslateAccessor.class.isAssignableFrom(StringTranslate.class)) {
            throw new AssertionError("legacy accessor");
        }
        var calls = new ArrayList<String>();
        var entities = new EntityRegisterEvent((type, ns, name, id) -> calls.add(name),
                (type, ns, name, id, a, b) -> calls.add(name));
        entities.register(net.minecraft.Entity.class, "one", 1);
        entities.register(net.minecraft.Entity.class, "two", 2, 3, 4);
        if (!calls.equals(java.util.List.of("one", "two"))) throw new AssertionError(calls);
        var recipes = new RecipeRegistryEvent();
        var recipe = recipes.registerShapedRecipe(null, false, 3F, new Object[]{"a"});
        if (recipe.getDifficulty().orElseThrow() != 3F || recipes.getShapedRecipes().size() != 1) {
            throw new AssertionError("legacy recipe overload");
        }
        if (!FishLoader.isServer()) {
            var paths = new ArrayList<String>();
            new SoundsRegisterEvent(paths::add).register("probe.ogg");
            if (!paths.equals(java.util.List.of("probe.ogg"))) throw new AssertionError(paths);
        }
    }
}
