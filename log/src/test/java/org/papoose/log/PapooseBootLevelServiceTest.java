// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleEvent;
import org.osgi.framework.ServiceEvent;
import org.osgi.framework.ServiceListener;
import org.osgi.framework.ServiceReference;
import org.osgi.framework.ServiceRegistration;
import org.osgi.service.log.LogEntry;
import org.osgi.service.log.LogListener;
import org.osgi.service.log.LogReaderService;
import org.osgi.service.log.LogService;
import org.papoose.core.Papoose;
import org.papoose.core.PapooseConstants;
import org.papoose.core.spi.BundleStore;
import org.papoose.core.spi.Store;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Hashtable;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Tests the log service, the thread pool and the stop of {@link PapooseBootLevelService}. */
public class PapooseBootLevelServiceTest {
    private static final long WAIT_MILLIS = 10000;
    private static final String[] REGISTRATION_FIELDS = {
        "logServiceRegistration", "logReaderServiceRegistration"
    };

    private volatile boolean rejectTasks;
    private final ThreadPoolExecutor frameworkExecutor =
            new ThreadPoolExecutor(2, 2, 1, TimeUnit.HOURS, new LinkedBlockingQueue<>()) {
                @Override
                public void execute(Runnable command) {
                    if (rejectTasks) {
                        throw new RejectedExecutionException();
                    }

                    super.execute(command);
                }
            };
    private final Properties properties = new Properties();
    private final PapooseBootLevelService service = new PapooseBootLevelService();
    private Papoose papoose;
    private Set<Thread> threadsBefore;

    @Before
    public void before() {
        frameworkExecutor.prestartAllCoreThreads();
    }

    @After
    public void after() throws Exception {
        papoose.stop();
        frameworkExecutor.shutdown();
        assertTrue(frameworkExecutor.awaitTermination(WAIT_MILLIS, TimeUnit.MILLISECONDS));
    }

    @Test
    public void testEntryHasCallingBundle() throws Exception {
        BlockingQueue<LogEntry> entries = new LinkedBlockingQueue<>();
        LogService logService = start(entries::add);
        BundleContext context = papoose.getSystemBundleContext();
        Bundle caller = context.getBundle();
        assertNotNull(caller);

        logService.log(LogService.LOG_INFO, "a");

        LogEntry entry = entries.poll(WAIT_MILLIS, TimeUnit.MILLISECONDS);
        assertNotNull(entry);
        assertSame(caller, entry.getBundle());
    }

    @Test
    public void testServiceOfStoppedLogServiceStillLogs() throws Exception {
        LogService logService = start(entry -> {});
        LogServiceImpl shared = sharedLogService();

        service.stop();
        logService.log(LogService.LOG_INFO, "a");

        assertEquals("a", shared.getLog().nextElement().getMessage());
    }

    @Test
    public void testStopEndsOwnThreads() throws Exception {
        CountDownLatch delivered = new CountDownLatch(1);
        LogService logService = start(entry -> delivered.countDown());
        logService.log(LogService.LOG_INFO, "a");
        await(delivered);
        Set<Thread> threads = newThreads();
        assertEquals(1, threads.size());

        service.stop();

        assertAllEnd(threads);
    }

    @Test
    public void testStopDeliversEntriesThatWait() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch delivered = new CountDownLatch(2);
        LogService logService =
                start(
                        entry -> {
                            entered.countDown();
                            await(release);
                            delivered.countDown();
                        });
        logService.log(LogService.LOG_INFO, "a");
        logService.log(LogService.LOG_INFO, "b");
        await(entered);
        Set<Thread> threads = newThreads();
        assertEquals(1, threads.size());

        service.stop();
        release.countDown();

        await(delivered);
        assertAllEnd(threads);
    }

    @Test
    public void testStopKeepsFrameworkThreadPool() throws Exception {
        properties.setProperty(PapooseBootLevelService.LOG_SERVICE_USE_PAPOOSE_THREAD_POOL, "true");
        CountDownLatch delivered = new CountDownLatch(1);
        LogService logService = start(entry -> delivered.countDown());
        logService.log(LogService.LOG_INFO, "a");
        await(delivered);
        assertEquals(Collections.emptySet(), newThreads());

        service.stop();

        assertFalse(frameworkExecutor.isShutdown());
        assertFalse(frameworkExecutor.allowsCoreThreadTimeOut());
        assertEquals(1, frameworkExecutor.getKeepAliveTime(TimeUnit.HOURS));
        assertEquals(2, frameworkExecutor.getPoolSize());
    }

    @Test
    public void testStopCompletesIfLogServiceIsUnregistered() throws Exception {
        assertFailedStopCompletes(0, "logServiceRegistration");
    }

    @Test
    public void testStopCompletesIfLogReaderServiceIsUnregistered() throws Exception {
        assertFailedStopCompletes(0, "logReaderServiceRegistration");
    }

    @Test
    public void testStopKeepsLaterExceptions() throws Exception {
        assertFailedStopCompletes(1, REGISTRATION_FIELDS);
    }

    @Test
    public void testStopCompletesIfStepsThrowSameError() throws Exception {
        CountDownLatch delivered = new CountDownLatch(1);
        LogService logService = start(entry -> delivered.countDown());
        logService.log(LogService.LOG_INFO, "a");
        await(delivered);
        Set<Thread> threads = newThreads();
        assertEquals(1, threads.size());
        Error error = new Error();
        ServiceRegistration registration =
                proxy(
                        ServiceRegistration.class,
                        (proxy, method, arguments) -> {
                            throw error;
                        });
        for (String name : REGISTRATION_FIELDS) {
            unregister(name);
            registrationField(name).set(service, registration);
        }

        Error thrown = assertThrows(Error.class, service::stop);

        assertSame(error, thrown);
        assertAllEnd(threads);
    }

    @Test
    public void testFailedStopKeepsFrameworkThreadPool() throws Exception {
        properties.setProperty(PapooseBootLevelService.LOG_SERVICE_USE_PAPOOSE_THREAD_POOL, "true");
        start(entry -> {});
        unregister("logServiceRegistration");

        assertThrows(IllegalStateException.class, service::stop);

        assertFalse(frameworkExecutor.isShutdown());
        assertFalse(frameworkExecutor.allowsCoreThreadTimeOut());
        assertEquals(1, frameworkExecutor.getKeepAliveTime(TimeUnit.HOURS));
    }

    @Test
    public void testStartDuringStopDoesNothing() throws Exception {
        start(entry -> {});
        BundleContext context = papoose.getSystemBundleContext();
        CountDownLatch unregistering = new CountDownLatch(2);
        context.addServiceListener(
                event -> {
                    if (event.getType() == ServiceEvent.UNREGISTERING) {
                        service.start(papoose);
                        unregistering.countDown();
                    }
                });

        service.stop();

        assertEquals(0, unregistering.getCount());
        assertUnregistered();
    }

    @Test
    public void testRestartDuringStopDoesNothing() throws Exception {
        start(entry -> {});
        CountDownLatch unregistering = new CountDownLatch(1);
        papoose.getSystemBundleContext()
                .addServiceListener(
                        event -> {
                            if (event.getType() == ServiceEvent.UNREGISTERING) {
                                service.stop();
                                service.start(papoose);
                                unregistering.countDown();
                            }
                        });

        service.stop();

        assertEquals(0, unregistering.getCount());
        assertUnregistered();
    }

    @Test
    public void testStopDuringStartDoesNothing() throws Exception {
        start(entry -> {});
        service.stop();
        CountDownLatch registered = new CountDownLatch(1);
        BundleContext context = papoose.getSystemBundleContext();
        context.addServiceListener(
                event -> {
                    if (event.getType() == ServiceEvent.REGISTERED) {
                        service.stop();
                        registered.countDown();
                    }
                });

        service.start(papoose);

        assertEquals(0, registered.getCount());
        assertNotNull(context.getServiceReference(LogService.class.getName()));

        service.stop();

        assertUnregistered();
    }

    @Test
    public void testFrameworkStartIsLogged() throws Exception {
        properties.setProperty(PapooseConstants.PAPOOSE_BOOT_LEVEL_SERVICES, "test.log");
        properties.setProperty("test.log", PapooseBootLevelService.class.getName());
        createFramework();
        papoose.init();
        BlockingQueue<LogEntry> entries = new LinkedBlockingQueue<>();
        LogReaderService reader = logReaderService();
        reader.addLogListener(
                entry -> {
                    if (entry.getMessage().startsWith("FrameworkEvent")) {
                        entries.add(entry);
                    }
                });

        papoose.start();

        LogEntry entry = nextEntry(entries);
        assertEquals("FrameworkEvent STARTED", entry.getMessage());
        assertEquals(LogService.LOG_INFO, entry.getLevel());
        assertEquals(0, entry.getBundle().getBundleId());
        assertNull(entry.getServiceReference());
        assertNull(entry.getException());
    }

    @Test
    public void testServiceAndBundleEventsAreLogged() throws Exception {
        BlockingQueue<LogEntry> entries = new LinkedBlockingQueue<>();
        LogService logService = start(entries::add);
        BundleContext context = papoose.getSystemBundleContext();
        Bundle bundle = context.getBundle();

        ServiceRegistration registration =
                context.registerService(Object.class.getName(), new Object(), null);
        ServiceReference reference = registration.getReference();
        registration.setProperties(new Hashtable<>());
        registration.unregister();
        logService.log(LogService.LOG_INFO, "direct");

        String[] messages = {
            "ServiceEvent REGISTERED", "ServiceEvent MODIFIED", "ServiceEvent UNREGISTERING"
        };
        for (String message : messages) {
            LogEntry entry = nextEntry(entries);
            assertEquals(message, entry.getMessage());
            assertSame(bundle, entry.getBundle());
            assertEquals(reference, entry.getServiceReference());
        }
        assertEquals("direct", nextEntry(entries).getMessage());

        papoose.getBundleManager().fireBundleEvent(new BundleEvent(BundleEvent.UPDATED, bundle));

        LogEntry entry = nextEntry(entries);
        assertEquals("BundleEvent UPDATED", entry.getMessage());
        assertSame(bundle, entry.getBundle());
    }

    @Test
    public void testStartAndStopLogOwnServiceEvents() throws Exception {
        start(entry -> {});
        LogServiceImpl shared = sharedLogService();

        List<String> started = Arrays.asList("ServiceEvent REGISTERED", "ServiceEvent REGISTERED");
        assertEquals(started, messages(shared));

        service.stop();

        List<String> stopped =
                Arrays.asList(
                        "ServiceEvent UNREGISTERING",
                        "ServiceEvent UNREGISTERING",
                        "ServiceEvent REGISTERED",
                        "ServiceEvent REGISTERED");
        assertEquals(stopped, messages(shared));

        BundleContext context = papoose.getSystemBundleContext();
        context.registerService(Object.class.getName(), new Object(), null);

        assertEquals(stopped, messages(shared));

        service.start(papoose);
        LogServiceImpl restarted = sharedLogService();

        assertEquals(started, messages(restarted));

        context.registerService(Object.class.getName(), new Object(), null);

        assertEquals(3, messages(restarted).size());
        assertEquals(stopped, messages(shared));
    }

    @Test
    public void testFailedStartReleasesResources() throws Exception {
        start(entry -> {});
        service.stop();
        List<LogServiceImpl> failed = new ArrayList<>();
        BundleContext context = papoose.getSystemBundleContext();
        ServiceListener listener =
                event -> {
                    String[] classes =
                            (String[]) event.getServiceReference().getProperty("objectClass");
                    if (event.getType() == ServiceEvent.REGISTERED
                            && classes[0].equals(LogReaderService.class.getName())) {
                        failed.add(sharedLogService());

                        // The framework cannot report the exception of this listener.
                        rejectTasks = true;
                        throw new IllegalStateException();
                    }
                };
        context.addServiceListener(listener);

        assertThrows(RejectedExecutionException.class, () -> service.start(papoose));

        rejectTasks = false;
        context.removeServiceListener(listener);
        assertNull(context.getServiceReference(LogService.class.getName()));
        assertNull(sharedLogService());
        List<String> messages = messages(failed.get(0));

        context.registerService(Object.class.getName(), new Object(), null);

        assertEquals(messages, messages(failed.get(0)));

        service.start(papoose);

        assertNotNull(context.getServiceReference(LogService.class.getName()));

        service.stop();

        assertNull(context.getServiceReference(LogService.class.getName()));
    }

    private LogServiceImpl sharedLogService() {
        try {
            Field field = PapooseBootLevelService.class.getDeclaredField("logService");
            field.setAccessible(true);

            return (LogServiceImpl) field.get(service);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Returns the messages of the log. The newest message is first. */
    private static List<String> messages(LogServiceImpl logService) {
        List<String> messages = new ArrayList<>();
        for (LogEntry entry : Collections.list(logService.getLog())) {
            messages.add(entry.getMessage());
        }

        return messages;
    }

    private static LogEntry nextEntry(BlockingQueue<LogEntry> entries) throws Exception {
        LogEntry entry = entries.poll(WAIT_MILLIS, TimeUnit.MILLISECONDS);
        assertNotNull(entry);

        return entry;
    }

    /**
     * Unregisters services before the stop. Checks that the stop throws an exception, removes both
     * services and ends the threads. Then checks that the service starts again.
     */
    private void assertFailedStopCompletes(int suppressed, String... registrationFields)
            throws Exception {
        CountDownLatch delivered = new CountDownLatch(1);
        LogService logService = start(entry -> delivered.countDown());
        logService.log(LogService.LOG_INFO, "a");
        await(delivered);
        Set<Thread> threads = newThreads();
        assertEquals(1, threads.size());
        for (String registrationField : registrationFields) {
            unregister(registrationField);
        }

        IllegalStateException exception = assertThrows(IllegalStateException.class, service::stop);

        assertEquals(suppressed, exception.getSuppressed().length);
        for (Throwable later : exception.getSuppressed()) {
            assertEquals(IllegalStateException.class, later.getClass());
        }
        assertUnregistered();
        assertAllEnd(threads);

        service.start(papoose);

        BundleContext context = papoose.getSystemBundleContext();
        assertNotNull(context.getServiceReference(LogService.class.getName()));
        assertNotNull(context.getServiceReference(LogReaderService.class.getName()));

        service.stop();

        assertUnregistered();
    }

    private void assertUnregistered() {
        BundleContext context = papoose.getSystemBundleContext();
        assertNull(context.getServiceReference(LogService.class.getName()));
        assertNull(context.getServiceReference(LogReaderService.class.getName()));
    }

    /** Unregisters the service of a registration field, and does not change the field. */
    private void unregister(String registrationField) throws Exception {
        Field field = registrationField(registrationField);
        ServiceRegistration registration = (ServiceRegistration) field.get(service);
        registration.unregister();
    }

    private static Field registrationField(String name) throws Exception {
        Field field = PapooseBootLevelService.class.getDeclaredField(name);
        field.setAccessible(true);

        return field;
    }

    /** Starts the framework and the service, and adds a log listener. */
    private LogService start(LogListener listener) throws Exception {
        createFramework();
        papoose.start();
        threadsBefore = Thread.getAllStackTraces().keySet();

        service.start(papoose);

        LogReaderService logReaderService = logReaderService();
        logReaderService.addLogListener(listener);

        BundleContext context = papoose.getSystemBundleContext();
        ServiceReference reference = context.getServiceReference(LogService.class.getName());

        return (LogService) context.getService(reference);
    }

    private void createFramework() {
        Store store = proxy(Store.class, (proxy, method, arguments) -> empty(method));
        papoose = new Papoose(store, frameworkExecutor, properties);
    }

    private LogReaderService logReaderService() {
        BundleContext context = papoose.getSystemBundleContext();
        ServiceReference reference = context.getServiceReference(LogReaderService.class.getName());

        return (LogReaderService) context.getService(reference);
    }

    /** Returns the result of a store without bundles for a method of the store interfaces. */
    private static Object empty(Method method) {
        Class<?> type = method.getReturnType();
        if (type == List.class) {
            return Collections.emptyList();
        }
        if (type == BundleStore.class) {
            return proxy(BundleStore.class, (proxy, storeMethod, arguments) -> empty(storeMethod));
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }

        return null;
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        ClassLoader loader = PapooseBootLevelServiceTest.class.getClassLoader();
        Object proxy = Proxy.newProxyInstance(loader, new Class<?>[] {type}, handler);

        return type.cast(proxy);
    }

    private Set<Thread> newThreads() {
        Set<Thread> threads = new HashSet<>(Thread.getAllStackTraces().keySet());
        threads.removeAll(threadsBefore);

        return threads;
    }

    private static void assertAllEnd(Set<Thread> threads) throws InterruptedException {
        for (Thread thread : threads) {
            thread.join(WAIT_MILLIS);
            assertFalse(thread + " is alive", thread.isAlive());
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(WAIT_MILLIS, TimeUnit.MILLISECONDS));
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
