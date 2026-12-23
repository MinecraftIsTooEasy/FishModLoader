package org.moddedmite.fishloader.api;

import net.fabricmc.loader.api.LanguageAdapter;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import org.junit.jupiter.api.Test;
import org.moddedmite.fishloader.api.internal.LoaderAccess;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

public class LoaderTest {
    public static final AtomicInteger calls = new AtomicInteger();
    public static final Runnable field = calls::incrementAndGet;
    public static void invoke() { calls.incrementAndGet(); }

    @Test
    void versionParsingAndAdaptersWorkWithoutCore() throws Exception {
        var parent = getClass().getClassLoader();
        assertThrows(ClassNotFoundException.class, () -> parent.loadClass("net.xiaoyu233.fml.FishLoader"));
        assertTrue(VersionPredicate.parse(">=4.0.0 <5").test(Version.parse("4.1.0")));
        var adapter = LanguageAdapter.getDefault();
        assertThrows(IllegalStateException.class, Loader::getInstance);
        assertThrows(IllegalStateException.class, () -> adapter.create(null, getClass().getName(), LoaderTest.class));

        var runtime = (Loader) Proxy.newProxyInstance(parent, new Class<?>[]{Loader.class},
                (proxy, method, args) -> { throw new AssertionError("Unexpected query " + method); });
        var game = new ClassLoader(parent) {};
        LoaderAccess.install(runtime, game);
        LoaderAccess.install(runtime, game);
        assertSame(runtime, Loader.getInstance());
        assertThrows(IllegalStateException.class, () -> LoaderAccess.install(runtime, parent));
        var thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(ClassLoader.getPlatformClassLoader());
            String name = getClass().getName();
            assertNotNull(adapter.create(null, name, LoaderTest.class));
            assertSame(field, adapter.create(null, name + "::field", Runnable.class));
            adapter.create(null, name + "::invoke", Runnable.class).run();
            assertEquals(1, calls.get());
        } finally {
            thread.setContextClassLoader(previous);
        }
    }
}
