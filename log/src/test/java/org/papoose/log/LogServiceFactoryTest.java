// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;
import org.osgi.service.log.LogEntry;
import org.osgi.service.log.LogService;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;

/** Tests the log entries of the log services that {@link LogServiceFactory} creates. */
public class LogServiceFactoryTest {
    private static final Exception EXCEPTION = new IllegalStateException();

    private final Bundle caller = proxy(Bundle.class);
    private final Bundle owner = proxy(Bundle.class);
    private final ServiceReference reference = reference(owner);
    private final LogServiceImpl shared =
            new LogServiceImpl(proxy(BundleContext.class), proxy(ExecutorService.class));
    private final LogServiceFactory factory = new LogServiceFactory(shared);
    private final LogService logService = service(caller);

    @Test
    public void testLog() {
        logService.log(LogService.LOG_INFO, "a");

        assertLastEntry(caller, null, LogService.LOG_INFO, "a", null);
    }

    @Test
    public void testLogWithException() {
        logService.log(LogService.LOG_ERROR, "a", EXCEPTION);

        assertLastEntry(caller, null, LogService.LOG_ERROR, "a", EXCEPTION);
    }

    @Test
    public void testLogWithReference() {
        logService.log(reference, LogService.LOG_INFO, "a");

        assertLastEntry(caller, reference, LogService.LOG_INFO, "a", null);
    }

    @Test
    public void testLogWithReferenceAndException() {
        logService.log(reference, LogService.LOG_ERROR, "a", EXCEPTION);

        assertLastEntry(caller, reference, LogService.LOG_ERROR, "a", EXCEPTION);
    }

    @Test
    public void testLogWithNullReference() {
        logService.log(null, LogService.LOG_INFO, "a");

        assertLastEntry(caller, null, LogService.LOG_INFO, "a", null);

        logService.log(null, LogService.LOG_ERROR, "b", EXCEPTION);

        assertLastEntry(caller, null, LogService.LOG_ERROR, "b", EXCEPTION);
    }

    @Test
    public void testEntryKeepsEachLevel() {
        for (int level : new int[] {Integer.MIN_VALUE, -12, 0, 5, Integer.MAX_VALUE}) {
            logService.log(level, "a");
            assertLastEntry(caller, null, level, "a", null);

            logService.log(level, "b", EXCEPTION);
            assertLastEntry(caller, null, level, "b", EXCEPTION);

            logService.log(reference, level, "c");
            assertLastEntry(caller, reference, level, "c", null);

            logService.log(reference, level, "d", EXCEPTION);
            assertLastEntry(caller, reference, level, "d", EXCEPTION);
        }
    }

    @Test
    public void testBundlesShareOneLog() {
        LogService other = service(owner);
        assertNotSame(logService, other);

        logService.log(LogService.LOG_INFO, "a");
        other.log(LogService.LOG_INFO, "b");
        logService.log(LogService.LOG_INFO, "c");

        List<String> messages = new ArrayList<>();
        List<Bundle> bundles = new ArrayList<>();
        for (LogEntry entry : Collections.list(shared.getLog())) {
            messages.add(entry.getMessage());
            bundles.add(entry.getBundle());
        }
        assertEquals(Arrays.asList("c", "b", "a"), messages);
        assertEquals(Arrays.asList(caller, owner, caller), bundles);
    }

    @Test
    public void testReleasedServiceStillLogs() {
        shared.start();
        factory.ungetService(caller, null, logService);

        logService.log(LogService.LOG_INFO, "a");

        assertLastEntry(caller, null, LogService.LOG_INFO, "a", null);

        shared.stop();
        logService.log(reference, LogService.LOG_INFO, "b");

        assertLastEntry(caller, reference, LogService.LOG_INFO, "b", null);
    }

    @Test
    public void testDirectCallHasNoBundle() {
        shared.log(LogService.LOG_INFO, "a");

        assertNull(shared.getLog().nextElement().getBundle());

        shared.log(reference, LogService.LOG_INFO, "b");

        assertNull(shared.getLog().nextElement().getBundle());
        assertSame(reference, shared.getLog().nextElement().getServiceReference());
    }

    private void assertLastEntry(
            Bundle bundle,
            ServiceReference serviceReference,
            int level,
            String message,
            Throwable exception) {
        LogEntry entry = shared.getLog().nextElement();
        assertSame(bundle, entry.getBundle());
        assertSame(serviceReference, entry.getServiceReference());
        assertEquals(level, entry.getLevel());
        assertEquals(message, entry.getMessage());
        assertSame(exception, entry.getException());
    }

    private LogService service(Bundle bundle) {
        return (LogService) factory.getService(bundle, null);
    }

    private static ServiceReference reference(Bundle bundle) {
        return (ServiceReference)
                Proxy.newProxyInstance(
                        LogServiceFactoryTest.class.getClassLoader(),
                        new Class<?>[] {ServiceReference.class},
                        (proxy, method, arguments) ->
                                method.getName().equals("getBundle") ? bundle : null);
    }

    /** Creates a proxy that is equal only to itself. All other calls return {@code null}. */
    private static <T> T proxy(Class<T> type) {
        Object proxy =
                Proxy.newProxyInstance(
                        LogServiceFactoryTest.class.getClassLoader(),
                        new Class<?>[] {type},
                        (self, method, arguments) ->
                                method.getName().equals("equals") ? self == arguments[0] : null);

        return type.cast(proxy);
    }
}
