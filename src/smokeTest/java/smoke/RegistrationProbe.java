package smoke;

import com.google.common.eventbus.Subscribe;
import net.xiaoyu233.fml.reload.event.BlockRegistryEvent;
import net.xiaoyu233.fml.reload.event.ItemRegistryEvent;
import net.xiaoyu233.fml.reload.event.MITEEvents;

import java.util.ArrayList;
import java.util.List;

public final class RegistrationProbe {
    private final List<String> received = new ArrayList<>();

    @Subscribe
    public void onItems(ItemRegistryEvent event) {
        received.add("items");
    }

    @Subscribe
    public void onBlocks(BlockRegistryEvent event) {
        received.add("blocks");
    }

    static void verify(boolean ric) throws ReflectiveOperationException {
        var bus = MITEEvents.MITE_EVENT_BUS;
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
