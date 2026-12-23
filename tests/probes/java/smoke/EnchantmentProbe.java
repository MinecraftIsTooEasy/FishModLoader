package smoke;

import com.google.common.eventbus.Subscribe;
import net.minecraft.CreativeTabs;
import net.minecraft.Enchantment;
import net.minecraft.EnumRarity;
import net.minecraft.Item;
import net.xiaoyu233.fml.reload.event.EnchantmentRegistryEvent;

import java.util.Arrays;
import java.util.Objects;

public final class EnchantmentProbe {
    private int calls;
    private Enchantment registered;

    @Subscribe
    public void register(EnchantmentRegistryEvent event) {
        calls++;
        for (int id = Enchantment.enchantmentsList.length - 1; id >= 0; id--) {
            if (Enchantment.enchantmentsList[id] == null) {
                registered = new TestEnchantment(id);
                event.registerEnchantment(registered);
                return;
            }
        }
        throw new AssertionError("No free enchantment ID");
    }

    void checkRegistered() {
        // The game may defer Enchantment.<clinit> until the first registry read.
        var expected = Arrays.stream(Enchantment.enchantmentsList).filter(Objects::nonNull).toArray();
        if (calls != 1 || registered == null || Enchantment.enchantmentsList[registered.effectId] != registered) {
            throw new AssertionError("Expected one enchantment registration, received " + calls);
        }
        if (!Arrays.equals(expected, Enchantment.enchantmentsBookList)) {
            throw new AssertionError("Book list differs from the enchantment registry");
        }
    }

    private static final class TestEnchantment extends Enchantment {
        TestEnchantment(int id) { super(id, EnumRarity.rare, 1); }

        @Override public String getNameSuffix() { return "probe" + effectId; }
        @Override public boolean canEnchantItem(Item item) { return false; }
        @Override public boolean isOnCreativeTab(CreativeTabs tab) { return false; }
    }
}
