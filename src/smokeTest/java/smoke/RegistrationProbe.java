package smoke;

import com.google.common.eventbus.EventBus;
import com.google.common.eventbus.Subscribe;
import com.google.common.eventbus.SubscriberExceptionHandler;
import net.xiaoyu233.fml.reload.event.BlockRegistryEvent;
import net.xiaoyu233.fml.reload.event.EntityRegisterEvent;
import net.xiaoyu233.fml.reload.event.ItemRegistryEvent;
import net.xiaoyu233.fml.reload.event.MITEEvents;
import net.xiaoyu233.fml.reload.event.RecipeModifyEvent;
import net.xiaoyu233.fml.reload.event.RecipeRegistryEvent;

import java.util.ArrayList;
import java.util.List;

public final class RegistrationProbe {
    private final List<String> received = new ArrayList<>();
    private int entityRegistrations;

    @Subscribe
    public void onEntities(EntityRegisterEvent event) {
        entityRegistrations++;
    }

    void checkPreload(boolean enabled) {
        // RIC eagerly initializes EntityList only when preloading is enabled.
        if (entityRegistrations != (enabled ? 1 : 0)) {
            throw new AssertionError("PreLoadGameObjects=" + enabled + ", entity events=" + entityRegistrations);
        }
    }

    @Subscribe
    public void onItems(ItemRegistryEvent event) {
        received.add("items");
    }

    @Subscribe
    public void onBlocks(BlockRegistryEvent event) {
        received.add("blocks");
    }

    @Subscribe
    public void onRecipes(RecipeRegistryEvent event) {
        received.add("recipes");
    }

    @Subscribe
    public void onModifiers(RecipeModifyEvent event) {
        received.add("modifiers");
    }

    void checkGameEvents(boolean initialized) {
        var expected = initialized ? List.of("items", "blocks", "recipes", "modifiers") : List.of();
        if (!received.equals(expected)) {
            throw new AssertionError("Expected " + expected + ", received " + received);
        }
    }

    static void verify(boolean ric) throws ReflectiveOperationException {
        // Completing synthetic registrations must not finalize the game's event bus.
        EventBus bus = MITEEvents.MITE_EVENT_BUS.getClass()
                .getConstructor(SubscriberExceptionHandler.class).newInstance(MITEEvents.handler);
        var early = new RegistrationProbe();
        var late = new RegistrationProbe();
        bus.register(early);
        // Reverse phase order so that RIC's replay can be distinguished from live delivery.
        bus.post(new BlockRegistryEvent());
        bus.post(new ItemRegistryEvent());
        bus.register(late);
        if (ric) {
            var complete = bus.getClass().getMethod("completeBootstrap");
            complete.invoke(bus);
            complete.invoke(bus);
        }
        bus.post(new BlockRegistryEvent());
        bus.unregister(early);
        bus.unregister(late);
        var expectedLate = ric ? List.of("items", "blocks", "blocks") : List.of("blocks");
        if (!early.received.equals(List.of("blocks", "items", "blocks")) || !late.received.equals(expectedLate)) {
            throw new AssertionError("Incorrect event delivery: early=" + early.received + ", late=" + late.received);
        }
    }
}
