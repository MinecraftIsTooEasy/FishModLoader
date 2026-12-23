package net.xiaoyu233.fml.config;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.util.FieldReference;

import java.io.File;

@Deprecated(since = "4.0.0")
public class Configs {

    public static final ConfigRoot CONFIG = LoaderConfig.legacyRegistry().getRoot();
    public static final File CONFIG_FILE = LoaderConfig.INSTANCE.path().getFileName().toFile();

    public static void loadConfig() {
        FishLoader.loadConfig();
    }

    @Deprecated(since = "4.0.0")
    public static class Fix {
        public static final FieldReference<Boolean> TNT_FIX = LoaderConfig.TNT_FIX.entry.configRef;
        @Deprecated public static final FieldReference<Boolean> TNTFix = TNT_FIX;
    }

    @Deprecated(since = "4.0.0")
    public static class Server {
        public static final FieldReference<Boolean> ALLOW_CLIENT_MODS = LoaderConfig.ALLOW_CLIENT_MODS.entry.configRef;
    }

    @Deprecated(since = "4.0.0")
    public static class Client {
        public static final FieldReference<Integer> FPS_LIMIT = LoaderConfig.FPS_LIMIT.entry.configRef;
    }

    @Deprecated(since = "4.0.0")
    public static class Debug {
        public static final FieldReference<Boolean> DEBUG = LoaderConfig.DEBUG.entry.configRef;
        public static final FieldReference<Boolean> DEV_ENV = LoaderConfig.DEV_ENV.entry.configRef;
        @Deprecated public static final FieldReference<Boolean> DEVENV = DEV_ENV;
        public static final FieldReference<Boolean> PRINT_CLASSLOAD_INFO = LoaderConfig.PRINT_CLASSLOAD_INFO.entry.configRef;
        public static final FieldReference<Boolean> PRINT_ENTITY_DAMAGE_INFO = LoaderConfig.PRINT_ENTITY_DAMAGE_INFO.entry.configRef;

        @Deprecated(since = "4.0.0")
        public static class DumpClass {
            public static final FieldReference<Boolean> DUMP_CLASS = LoaderConfig.DUMP_CLASS.entry.configRef;
            public static final FieldReference<String> DUMP_PREFIX = LoaderConfig.DUMP_PREFIX.entry.configRef;
            public static final FieldReference<File> DUMP_PATH = LoaderConfig.DUMP_PATH.entry.configRef;
        }
    }
}
