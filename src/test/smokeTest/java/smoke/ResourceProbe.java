package smoke;

import net.fabricmc.api.ModInitializer;
import net.minecraft.ChatAllowedCharacters;
import net.minecraft.DefaultResourcePack;
import net.minecraft.Item;
import net.minecraft.Locale;
import net.minecraft.MetadataSerializer;
import net.minecraft.ReferenceFileWriter;
import net.minecraft.ResourceLocation;
import net.minecraft.Resource;
import net.minecraft.SimpleReloadableResourceManager;
import net.minecraft.StringTranslate;
import net.minecraft.TextureMetadataSection;
import net.minecraft.TextureMetadataSectionSerializer;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.ModResourceManager;
import net.xiaoyu233.fml.config.ModConfig;
import net.xiaoyu233.fml.config.ValueCodec;
import net.xiaoyu233.fml.relaunch.Bootstrap;
import net.xiaoyu233.fml.relaunch.ModEntrypoints;
import net.xiaoyu233.fml.reload.utils.LanguageLoader;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class ResourceProbe implements ModInitializer {
    private static int loaded;
    private static final List<String> events = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        Bootstrap.launch("smoke.ResourceProbe$Target", args, false);
        System.out.println("Resource probe passed");
    }

    @Override
    public Optional<ModConfig> createModConfig() {
        ModConfig config = ModConfig.create("resources.json", 1);
        config.define("general.enabled", true, ValueCodec.BOOLEAN);
        return Optional.of(config.onReload(() -> loaded++));
    }

    @Override
    public void onInitialize() {
        if (loaded != 1 || !ModResourceManager.getNamespaces().contains("test_assets")) {
            throw new AssertionError("New config hook or automatic namespace missing before main");
        }
        ModResourceManager.addResourcePackDomain("manual");
    }

    public static void reload(java.util.Map<String, String> translations, String language) {
        events.add(language);
    }

    public static final class Target {
        public static void main(String[] args) throws Exception {
            ModEntrypoints.initializeClient();
            var domains = ModResourceManager.getNamespaces();
            if (!domains.containsAll(List.of("minecraft", "fishloader", "test_assets", "manual"))
                    || domains.contains("fishmodloader") || domains.contains("test_alias")
                    || !FishLoader.hasMod("fishmodloader")) throw new AssertionError(domains);
            var serializer = new MetadataSerializer();
            serializer.registerMetadataSectionType(new TextureMetadataSectionSerializer(), TextureMetadataSection.class);
            var manager = new SimpleReloadableResourceManager(serializer);
            var defaults = new DefaultResourcePack(Files.createDirectories(Path.of("assets")).toFile());
            var clear = manager.getClass().getDeclaredMethod("clearResources");
            clear.setAccessible(true);
            Locale locale = new Locale();
            for (int i = 0; i < 2; i++) {
                clear.invoke(manager);
                manager.reloadResourcePack(defaults);
                checkSingle(manager, "fishloader", "lang/en_US.lang");
                checkSingle(manager, "test_assets", "lang/en_US.json");
                checkSingle(manager, "manual", "lang/en_US.json");
                checkShared(manager);
                var player = new PlayerPack();
                manager.reloadResourcePack(player);
                if (((LanguageLoader.PackSource) manager).fishloader$getPacks().size() != 5) {
                    throw new AssertionError("Stale pack sources");
                }
                locale.loadLocaleDataFiles(manager, List.of("en_US", "zh_CN"));
                check(locale, "fish.video.tab.general", "常规");
                check(locale, "options.videoTitle", "视频测试标题");
                check(locale, "test.fallback", "English");
                check(locale, "test.title", "本地翻译");
                check(locale, "test.both", "新翻译");
                check(locale, "test.format", "数值=%1$s");
                check(locale, "test.pack", "player");
                check(locale, "enchantment.slaying", "杀害");
                check(locale, "test.manual", "Manual domain");
                locale.loadLocaleDataFiles(manager, List.of("en_US"));
                check(locale, "test.title", "JSON default");
                check(locale, "enchantment.slaying", "Slaying");
                if (i == 1) {
                    player.invalidJson = true;
                    locale.loadLocaleDataFiles(manager, List.of("en_US"));
                    check(locale, "test.pack", "player");
                }
                if (player.open != 0) throw new AssertionError("Language streams leaked");
            }
            if (!events.equals(List.of("en_US", "zh_CN", "en_US", "en_US", "zh_CN", "en_US", "en_US"))) {
                throw new AssertionError(events);
            }
            checkFontMapping();
            checkReachNames();
        }

        private static void checkFontMapping() {
            // MITE 196 uses the position in font.txt plus 32 as an index into charWidth[256].
            String bitmap = ChatAllowedCharacters.allowedCharacters;
            if (bitmap.length() != 144 || bitmap.indexOf('A') + 32 != 'A' || bitmap.indexOf('é') + 32 != 130) {
                throw new AssertionError("Unexpected MITE 196 bitmap character table, length " + bitmap.length());
            }
            String text = "Български 中文";
            if (bitmap.indexOf('Б') >= 0 || bitmap.indexOf('中') >= 0
                    || !text.equals(ChatAllowedCharacters.filerAllowedCharacters(text))) {
                throw new AssertionError("Unicode text must bypass the bitmap table and remain valid input");
            }
        }

        // Exercise the transformed MITE 196 writer with both short and long translated names.
        private static void checkReachNames() throws Exception {
            // MITE 196 initializes blocks before tools to avoid a cycle through AchievementList.
            Class.forName("net.minecraft.Block");
            var dir = Files.createDirectories(Path.of("reference"));
            var writer = ReferenceFileWriter.class.getDeclaredMethod("writeItemReachFile", java.io.File.class);
            writer.setAccessible(true);
            StringTranslate.func_135063_a(Map.of(
                    Item.axeIron.getUnlocalizedName() + ".name", "铁斧",
                    Item.battleAxeIron.getUnlocalizedName() + ".name", "Hache de guerre",
                    Item.cudgelWood.getUnlocalizedName() + ".name", "短木棒",
                    Item.shovelIron.getUnlocalizedName() + ".name", "Iron Shovel",
                    Item.clubWood.getUnlocalizedName() + ".name", "Wooden Club"));
            writer.invoke(null, dir.toFile());
            var lines = Files.readAllLines(dir.resolve("item_reach.txt"));
            Map.of(Item.axeIron, "铁斧", Item.battleAxeIron, "Hache de guerre", Item.cudgelWood, "短木棒",
                    Item.shovelIron, "Shovel", Item.clubWood, "Club").forEach((item, name) -> {
                String prefix = "Item[" + item.itemID + "] " + name + ": +";
                if (lines.stream().noneMatch(line -> line.startsWith(prefix))) throw new AssertionError(prefix);
            });
        }

        private static void checkShared(SimpleReloadableResourceManager manager) throws Exception {
            var texture = new ResourceLocation("test_assets", "textures/example.txt", false);
            if (!texture.exists()) throw new AssertionError("MITE cannot verify the mod asset");
            var packs = ((LanguageLoader.PackSource) manager).fishloader$getPacks();
            var expected = List.of("fishloader", "test_assets", "test_override");
            var sources = ModResourceManager.resourceSources().stream().map(mod -> mod.getMetadata().getId()).toList();
            var loaded = packs.stream().skip(1).map(net.minecraft.ResourcePack::getPackName).toList();
            if (!(packs.getFirst() instanceof DefaultResourcePack) || !sources.equals(expected) || !loaded.equals(expected)) {
                throw new AssertionError("Unexpected resource order, sources=" + sources + ", packs=" + loaded);
            }
            var names = expected.subList(1, expected.size());
            var resources = manager.getAllResources(texture);
            if (resources.size() != 2) throw new AssertionError("Expected two mod resources");
            for (int index = 0; index < resources.size(); index++) {
                Resource resource = (Resource) resources.get(index);
                try (var stream = resource.getInputStream()) {
                    String actual = new String(stream.readAllBytes(), StandardCharsets.UTF_8).strip();
                    if (!actual.equals(names.get(index)) || !resource.hasMetadata()) throw new AssertionError(actual);
                    TextureMetadataSection meta = (TextureMetadataSection) resource.getMetadata("texture");
                    if (meta.getTextureBlur() != actual.equals("test_assets")) throw new AssertionError("Wrong metadata " + actual);
                }
            }
            try (var stream = manager.getResource(texture).getInputStream()) {
                String override = new String(stream.readAllBytes(), StandardCharsets.UTF_8).strip();
                if (!override.equals(names.getLast())) throw new AssertionError(override);
            }
        }

        private static void checkSingle(SimpleReloadableResourceManager manager, String domain, String file) throws Exception {
            var id = new ResourceLocation(domain, file, false);
            var resources = manager.getAllResources(id);
            if (resources.size() != 1) throw new AssertionError("Duplicate " + id);
            try (var all = ((Resource) resources.getFirst()).getInputStream();
                 var single = manager.getResource(id).getInputStream()) {
                if (all.read() != single.read()) throw new AssertionError(id);
            }
        }

        private static void check(Locale locale, String key, String expected) {
            String actual = locale.translateKey(key);
            if (!expected.equals(actual)) throw new AssertionError(key + " expected " + expected + ", got " + actual);
        }
    }

    private static final class PlayerPack implements net.minecraft.ResourcePack {
        int open;
        boolean invalidJson;
        public String getPackName() { return "player"; }
        public Set<String> getResourceDomains() { return Set.of("test_assets"); }
        public net.minecraft.MetadataSection getPackMetadata(MetadataSerializer metadata, String key) { return null; }
        public java.awt.image.BufferedImage getPackImage() { return null; }
        public boolean resourceExists(ResourceLocation id) {
            return id.getResourcePath().equals("lang/en_US.lang")
                    || (invalidJson && id.getResourcePath().equals("lang/en_US.json"));
        }
        public InputStream getInputStream(ResourceLocation id) {
            open++;
            String data = id.getResourcePath().endsWith(".json")
                    ? "{\"test.pack\":\"partial\",\"invalid\":[]}" : "test.pack=player";
            return new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)) {
                @Override public void close() { open--; }
            };
        }
    }
}
