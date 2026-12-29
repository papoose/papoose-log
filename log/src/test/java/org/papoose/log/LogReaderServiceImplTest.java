// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.osgi.framework.BundleContext;
import org.osgi.service.log.LogListener;
import org.osgi.service.log.LogReaderService;
import org.osgi.service.log.LogService;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;

/** Tests the removal of log listeners through {@link LogReaderServiceImpl}. */
public class LogReaderServiceImplTest {
    private final LogServiceImpl logService = createLogService();
    private final LogReaderServiceImpl factory = new LogReaderServiceImpl(logService);
    private final List<String> removed = new ArrayList<>();
    private final List<String> kept = new ArrayList<>();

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

    /** Creates a log service that calls its listeners in the thread that logs. */
    private static LogServiceImpl createLogService() {
        BundleContext context = proxy(BundleContext.class, (proxy, method, arguments) -> null);
        ExecutorService executorService =
                proxy(
                        ExecutorService.class,
                        (proxy, method, arguments) -> {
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
