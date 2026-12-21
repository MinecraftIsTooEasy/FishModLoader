package net.xiaoyu233.fml.reload.event;

import com.google.common.eventbus.SubscriberExceptionContext;
import net.xiaoyu233.fml.FishLoader;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** One failure boundary per outer registration post. The existing Guava bus owns delivery. */
public final class RegistrationDispatcher {
    private static final ThreadLocal<RegistrationDispatcher> active = new ThreadLocal<>();
    private static final ClassValue<AtomicInteger> counts = new ClassValue<>() {
        @Override
        protected AtomicInteger computeValue(Class<?> type) {
            return new AtomicInteger();
        }
    };

    private final Set<Class<?>> registrations = new HashSet<>();
    private final List<RuntimeException> failures = new ArrayList<>();

    private RegistrationDispatcher() {}

    public static void post(Object event) {
        // Guava queues nested posts on the same thread until the outer post drains.
        RegistrationDispatcher current = active.get();
        if (current != null) {
            current.dispatch(event);
            return;
        }

        RegistrationDispatcher batch = new RegistrationDispatcher();
        active.set(batch);
        try {
            batch.dispatch(event);
        } catch (RuntimeException | Error failure) {
            batch.failures.forEach(failure::addSuppressed);
            throw failure;
        } finally {
            active.remove();
        }
        if (!batch.failures.isEmpty()) {
            var failure = new IllegalStateException("Registration failed with " + batch.failures.size()
                    + " subscriber error(s) during " + FishLoader.getLifecyclePhase());
            batch.failures.forEach(failure::addSuppressed);
            throw failure;
        }
    }

    private void dispatch(Object event) {
        Class<?> type = event.getClass();
        registrations.add(type);
        int count = counts.get(type).incrementAndGet();
        long start = System.nanoTime();
        try {
            MITEEvents.MITE_EVENT_BUS.post(event);
        } finally {
            FishLoader.LOGGER.debug("Posted {} #{} during {} in {} µs", type.getSimpleName(), count,
                    FishLoader.getLifecyclePhase(), (System.nanoTime() - start) / 1000);
        }
    }

    static void handleException(Throwable exception, SubscriberExceptionContext context) {
        Class<?> event = context.getEvent().getClass();
        Class<?> listener = context.getSubscriber().getClass();
        String message = event.getSimpleName() + " in " + listener.getName() + "."
                + context.getSubscriberMethod().getName() + modDescription(listener)
                + " during " + FishLoader.getLifecyclePhase();
        RegistrationDispatcher batch = active.get();
        // RIC may substitute an event of the same type. Its replay bus remains independent.
        if (batch != null && context.getEventBus() == MITEEvents.MITE_EVENT_BUS && batch.registrations.contains(event)) {
            batch.failures.add(new IllegalStateException(message, exception));
        } else {
            FishLoader.LOGGER.error("Event subscriber failed for " + message, exception);
        }
    }

    private static String modDescription(Class<?> listener) {
        try {
            var source = listener.getProtectionDomain().getCodeSource();
            if (source == null || source.getLocation() == null) return "";
            Path path = Path.of(source.getLocation().toURI());
            var matches = FishLoader.getModsMap().values().stream().distinct()
                    .filter(mod -> mod.getCodeSourcePaths().contains(path))
                    .map(mod -> mod.getMetadata().getId()).limit(2).toList();
            return matches.size() == 1 ? " (mod " + matches.getFirst() + ")" : "";
        } catch (URISyntaxException | RuntimeException ignored) {
            // A generated class or a non-file code source may have no identifiable owner.
            return "";
        }
    }
}
