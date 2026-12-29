// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;
import org.osgi.service.log.LogListener;
import org.osgi.service.log.LogReaderService;
import org.osgi.service.log.LogService;
import org.papoose.core.Papoose;
import org.papoose.core.spi.BundleStore;
import org.papoose.core.spi.Store;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Tests the thread pool of {@link PapooseBootLevelService}. */
public class PapooseBootLevelServiceTest {
    private static final long WAIT_MILLIS = 10000;

    private final ThreadPoolExecutor frameworkExecutor =
            new ThreadPoolExecutor(2, 2, 1, TimeUnit.HOURS, new LinkedBlockingQueue<>());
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

    /** Starts the framework and the service, and adds a log listener. */
    private LogService start(LogListener listener) throws Exception {
        Store store = proxy(Store.class, (proxy, method, arguments) -> empty(method));
        papoose = new Papoose(store, frameworkExecutor, properties);
        papoose.start();
        threadsBefore = Thread.getAllStackTraces().keySet();

        service.start(papoose);

        BundleContext context = papoose.getSystemBundleContext();
        ServiceReference readerReference =
                context.getServiceReference(LogReaderService.class.getName());
        LogReaderService logReaderService = (LogReaderService) context.getService(readerReference);
        logReaderService.addLogListener(listener);

        ServiceReference reference = context.getServiceReference(LogService.class.getName());

        return (LogService) context.getService(reference);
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
