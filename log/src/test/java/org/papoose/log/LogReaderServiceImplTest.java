// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import org.junit.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleEvent;
import org.osgi.service.log.LogEntry;
import org.osgi.service.log.LogListener;
import org.osgi.service.log.LogReaderService;
import org.osgi.service.log.LogService;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

/** Tests the log reader services that {@link LogReaderServiceImpl} gives to bundles. */
public class LogReaderServiceImplTest {
    private final LogServiceImpl logService = createLogService();
    private final LogReaderServiceImpl factory = new LogReaderServiceImpl(logService);
    private final List<String> removed = new ArrayList<>();
    private final List<String> kept = new ArrayList<>();
    private Throwable rejection;

    @Test
    public void testRemovedListenerGetsNoEntries() {
        LogReaderService reader = (LogReaderService) factory.getService(null, null);
        LogListener listener = entry -> removed.add(entry.getMessage());
        reader.addLogListener(listener);
        reader.addLogListener(entry -> kept.add(entry.getMessage()));
        logService.log(LogService.LOG_INFO, "a");

        reader.removeLogListener(listener);
        logService.log(LogService.LOG_INFO, "b");

        assertEquals(Collections.singletonList("a"), removed);
        assertEquals(Arrays.asList("a", "b"), kept);
    }

    @Test
    public void testUngetServiceRemovesListenersOfBundle() {
        LogReaderService released = (LogReaderService) factory.getService(null, null);
        LogReaderService other = (LogReaderService) factory.getService(null, null);
        released.addLogListener(entry -> removed.add(entry.getMessage()));
        released.addLogListener(entry -> removed.add(entry.getMessage()));
        other.addLogListener(entry -> kept.add(entry.getMessage()));
        logService.log(LogService.LOG_INFO, "a");

        factory.ungetService(null, null, released);
        logService.log(LogService.LOG_INFO, "b");

        assertEquals(Arrays.asList("a", "a"), removed);
        assertEquals(Arrays.asList("a", "b"), kept);
    }

    @Test
    public void testGetLogReturnsEntriesAtTimeOfCall() {
        LogReaderService reader = (LogReaderService) factory.getService(null, null);
        logService.start();
        logService.log(LogService.LOG_INFO, "a");
        logService.log(LogService.LOG_INFO, "b");

        Enumeration<?> enumeration = reader.getLog();
        logService.setLimit(1);
        logService.log(LogService.LOG_INFO, "c");
        logService.stop();

        assertEquals("b", ((LogEntry) enumeration.nextElement()).getMessage());
        assertEquals("a", ((LogEntry) enumeration.nextElement()).getMessage());
        assertFalse(enumeration.hasMoreElements());
        assertThrows(NoSuchElementException.class, enumeration::nextElement);
    }

    @Test
    public void testGetLogOfEmptyLogStaysEmpty() {
        LogReaderService reader = (LogReaderService) factory.getService(null, null);

        Enumeration<?> enumeration = reader.getLog();
        logService.log(LogService.LOG_INFO, "a");

        assertFalse(enumeration.hasMoreElements());
        assertThrows(NoSuchElementException.class, enumeration::nextElement);
    }

    @Test
    public void testNegativeLimitIsRejected() {
        LogReaderService reader = (LogReaderService) factory.getService(null, null);
        reader.addLogListener(entry -> kept.add(entry.getMessage()));
        logService.setLimit(1);

        assertThrows(IllegalArgumentException.class, () -> logService.setLimit(-1));
        logService.log(LogService.LOG_INFO, "a");
        logService.log(LogService.LOG_INFO, "b");

        Enumeration<?> enumeration = reader.getLog();
        assertEquals("b", ((LogEntry) enumeration.nextElement()).getMessage());
        assertFalse(enumeration.hasMoreElements());
        assertEquals(Arrays.asList("a", "b"), kept);
    }

    @Test
    public void testLimitOfZeroKeepsNoEntries() {
        LogReaderService reader = (LogReaderService) factory.getService(null, null);
        reader.addLogListener(entry -> kept.add(entry.getMessage()));

        logService.setLimit(0);
        logService.log(LogService.LOG_INFO, "a");

        assertFalse(reader.getLog().hasMoreElements());
        assertEquals(Collections.singletonList("a"), kept);
    }

    @Test
    public void testRejectionDoesNotStopDeliveryToLaterListeners() {
        LogReaderService reader = (LogReaderService) factory.getService(null, null);
        reader.addLogListener(entry -> removed.add(entry.getMessage()));
        reader.addLogListener(entry -> kept.add(entry.getMessage()));
        List<Throwable> failures =
                Arrays.asList(new RejectedExecutionException(), new OutOfMemoryError());

        for (Throwable failure : failures) {
            rejection = failure;

            Throwable thrown =
                    assertThrows(Throwable.class, () -> logService.log(LogService.LOG_INFO, "a"));

            assertSame(failure, thrown);
        }
        logService.log(LogService.LOG_INFO, "b");

        assertEquals(Collections.singletonList("b"), removed);
        assertEquals(Arrays.asList("a", "a", "b"), kept);
    }

    @Test
    public void testRejectionOfEventDoesNotStopDeliveryToLaterListeners() {
        LogReaderService reader = (LogReaderService) factory.getService(null, null);
        reader.addLogListener(entry -> removed.add(entry.getMessage()));
        reader.addLogListener(entry -> kept.add(entry.getMessage()));
        Bundle bundle = proxy(Bundle.class, (proxy, method, arguments) -> null);
        rejection = new RejectedExecutionException();

        logService.bundleChanged(new BundleEvent(BundleEvent.STARTED, bundle));

        assertEquals(Collections.emptyList(), removed);
        assertEquals(Collections.singletonList("BundleEvent STARTED"), kept);
    }

    /**
     * Creates a log service that calls its listeners in the thread that logs. If {@link #rejection}
     * is set, the executor throws it one time.
     */
    private LogServiceImpl createLogService() {
        BundleContext context = proxy(BundleContext.class, (proxy, method, arguments) -> null);
        ExecutorService executorService =
                proxy(
                        ExecutorService.class,
                        (proxy, method, arguments) -> {
                            Throwable failure = rejection;
                            rejection = null;
                            if (failure != null) {
                                throw failure;
                            }

                            ((Runnable) arguments[0]).run();

                            return null;
                        });

        return new LogServiceImpl(context, executorService);
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        ClassLoader loader = LogReaderServiceImplTest.class.getClassLoader();
        Object proxy = Proxy.newProxyInstance(loader, new Class<?>[] {type}, handler);

        return type.cast(proxy);
    }
}
