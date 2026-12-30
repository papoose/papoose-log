// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.osgi.framework.AllServiceListener;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleEvent;
import org.osgi.framework.BundleListener;
import org.osgi.framework.FrameworkEvent;
import org.osgi.framework.FrameworkListener;
import org.osgi.framework.ServiceEvent;
import org.osgi.framework.ServiceListener;
import org.osgi.framework.ServiceReference;
import org.osgi.framework.SynchronousBundleListener;
import org.osgi.service.log.LogEntry;
import org.osgi.service.log.LogService;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

/** Tests the framework, bundle and service events that {@link LogServiceImpl} logs. */
public class LogServiceImplEventsTest {
    private static final List<String> ADD_METHODS =
            Arrays.asList("addFrameworkListener", "addBundleListener", "addServiceListener");
    private static final List<String> REMOVE_METHODS =
            Arrays.asList(
                    "removeFrameworkListener", "removeBundleListener", "removeServiceListener");

    private final List<FrameworkListener> frameworkListeners = new ArrayList<>();
    private final List<BundleListener> bundleListeners = new ArrayList<>();
    private final List<ServiceListener> serviceListeners = new ArrayList<>();
    private final Set<String> failingMethods = new HashSet<>();
    private final Bundle bundle = proxy(Bundle.class, (proxy, method, arguments) -> null);
    private final ServiceReference reference =
            proxy(
                    ServiceReference.class,
                    (proxy, method, arguments) ->
                            method.getName().equals("getBundle") ? bundle : null);
    private boolean rejectTasks;
    private final LogServiceImpl logService = createLogService();

    @Test
    public void testBundleEventEntries() {
        logService.start();

        assertBundleEntry(BundleEvent.INSTALLED, "BundleEvent INSTALLED");
        assertBundleEntry(BundleEvent.STARTED, "BundleEvent STARTED");
        assertBundleEntry(BundleEvent.STOPPED, "BundleEvent STOPPED");
        assertBundleEntry(BundleEvent.UPDATED, "BundleEvent UPDATED");
        assertBundleEntry(BundleEvent.UNINSTALLED, "BundleEvent UNINSTALLED");
        assertBundleEntry(BundleEvent.RESOLVED, "BundleEvent RESOLVED");
        assertBundleEntry(BundleEvent.UNRESOLVED, "BundleEvent UNRESOLVED");
    }

    @Test
    public void testServiceEventEntries() {
        logService.start();

        assertServiceEntry(ServiceEvent.REGISTERED, LogService.LOG_INFO, "ServiceEvent REGISTERED");
        assertServiceEntry(ServiceEvent.MODIFIED, LogService.LOG_DEBUG, "ServiceEvent MODIFIED");
        assertServiceEntry(
                ServiceEvent.UNREGISTERING, LogService.LOG_INFO, "ServiceEvent UNREGISTERING");
    }

    @Test
    public void testFrameworkEventEntries() {
        logService.start();
        Throwable throwable = new IllegalStateException();

        assertFrameworkEntry(FrameworkEvent.STARTED, null, "FrameworkEvent STARTED");
        assertFrameworkEntry(
                FrameworkEvent.PACKAGES_REFRESHED, null, "FrameworkEvent PACKAGES REFRESHED");
        assertFrameworkEntry(
                FrameworkEvent.STARTLEVEL_CHANGED, null, "FrameworkEvent STARTLEVEL CHANGED");
        assertFrameworkEntry(FrameworkEvent.WARNING, throwable, "FrameworkEvent WARNING");
        assertFrameworkEntry(FrameworkEvent.INFO, throwable, "FrameworkEvent INFO");

        fireFrameworkEvent(FrameworkEvent.ERROR, throwable);

        assertLastEntry(null, LogService.LOG_ERROR, "FrameworkEvent ERROR", throwable);
    }

    @Test
    public void testStartAddsListenersOneTime() {
        logService.start();
        logService.start();

        assertListeners(1);
        assertTrue(serviceListeners.get(0) instanceof AllServiceListener);
        assertFalse(bundleListeners.get(0) instanceof SynchronousBundleListener);
    }

    @Test
    public void testRestartLogsEachEventOneTime() {
        logService.start();
        logService.stop();

        assertListeners(0);

        logService.start();
        fireAll();

        assertListeners(1);
        assertEquals(3, entryCount());
    }

    @Test
    public void testLateEventOfStoppedServiceIsNotLogged() {
        logService.start();
        FrameworkListener frameworkListener = frameworkListeners.get(0);
        BundleListener bundleListener = bundleListeners.get(0);
        ServiceListener serviceListener = serviceListeners.get(0);
        logService.stop();
        logService.start();

        frameworkListener.frameworkEvent(new FrameworkEvent(FrameworkEvent.STARTED, bundle, null));
        bundleListener.bundleChanged(new BundleEvent(BundleEvent.STARTED, bundle));
        serviceListener.serviceChanged(new ServiceEvent(ServiceEvent.MODIFIED, reference));

        assertEquals(0, entryCount());
    }

    @Test
    public void testFailedStartRemovesListeners() {
        for (String method : ADD_METHODS) {
            failingMethods.add(method);

            FailureException failure = assertThrows(FailureException.class, logService::start);

            assertEquals(method, failure.getMessage());
            assertListeners(0);
            failingMethods.clear();
        }

        logService.start();
        fireAll();

        assertEquals(3, entryCount());
    }

    @Test
    public void testFailedStepOfStopDoesNotKeepOtherListeners() {
        for (String method : REMOVE_METHODS) {
            logService.start();
            failingMethods.add(method);

            assertThrows(FailureException.class, logService::stop);

            assertEquals(
                    1,
                    frameworkListeners.size() + bundleListeners.size() + serviceListeners.size());
            fireAll();
            assertEquals(0, entryCount());
            failingMethods.clear();
            frameworkListeners.clear();
            bundleListeners.clear();
            serviceListeners.clear();
        }
    }

    @Test
    public void testStopKeepsLaterExceptions() {
        logService.start();
        failingMethods.addAll(REMOVE_METHODS);

        FailureException failure = assertThrows(FailureException.class, logService::stop);

        assertEquals(2, failure.getSuppressed().length);
        failingMethods.clear();
    }

    @Test
    public void testRejectedDeliveryDoesNotReachFramework() {
        logService.addLogListener(entry -> {});
        logService.start();
        rejectTasks = true;

        fireAll();

        assertEquals(3, entryCount());
    }

    private void assertBundleEntry(int type, String message) {
        for (BundleListener listener : bundleListeners) {
            listener.bundleChanged(new BundleEvent(type, bundle));
        }

        assertLastEntry(null, LogService.LOG_INFO, message, null);
    }

    private void assertServiceEntry(int type, int level, String message) {
        for (ServiceListener listener : serviceListeners) {
            listener.serviceChanged(new ServiceEvent(type, reference));
        }

        assertLastEntry(reference, level, message, null);
    }

    private void assertFrameworkEntry(int type, Throwable throwable, String message) {
        fireFrameworkEvent(type, throwable);

        assertLastEntry(null, LogService.LOG_INFO, message, null);
    }

    private void fireFrameworkEvent(int type, Throwable throwable) {
        for (FrameworkListener listener : frameworkListeners) {
            listener.frameworkEvent(new FrameworkEvent(type, bundle, throwable));
        }
    }

    /** Gives one framework event, one bundle event and one service event to the listeners. */
    private void fireAll() {
        fireFrameworkEvent(FrameworkEvent.STARTED, null);
        for (BundleListener listener : bundleListeners) {
            listener.bundleChanged(new BundleEvent(BundleEvent.STARTED, bundle));
        }
        for (ServiceListener listener : serviceListeners) {
            listener.serviceChanged(new ServiceEvent(ServiceEvent.MODIFIED, reference));
        }
    }

    private void assertLastEntry(
            ServiceReference serviceReference, int level, String message, Throwable exception) {
        LogEntry entry = logService.getLog().nextElement();
        assertEquals(message, entry.getMessage());
        assertSame(bundle, entry.getBundle());
        assertSame(serviceReference, entry.getServiceReference());
        assertEquals(level, entry.getLevel());
        assertSame(exception, entry.getException());
    }

    private void assertListeners(int count) {
        assertEquals(count, frameworkListeners.size());
        assertEquals(count, bundleListeners.size());
        assertEquals(count, serviceListeners.size());
    }

    private int entryCount() {
        return Collections.list(logService.getLog()).size();
    }

    /**
     * Creates a log service with a bundle context that records the listeners. The context does not
     * record the service listener of a service tracker, which has a filter. The executor runs no
     * task.
     */
    private LogServiceImpl createLogService() {
        BundleContext context =
                proxy(
                        BundleContext.class,
                        (proxy, method, arguments) -> {
                            String name = method.getName();
                            boolean tracker =
                                    name.equals("addServiceListener") && arguments.length == 2;
                            if (failingMethods.contains(name) && !tracker) {
                                throw new FailureException(name);
                            }

                            switch (name) {
                                case "addFrameworkListener":
                                    frameworkListeners.add((FrameworkListener) arguments[0]);
                                    return null;

                                case "removeFrameworkListener":
                                    frameworkListeners.remove(arguments[0]);
                                    return null;

                                case "addBundleListener":
                                    bundleListeners.add((BundleListener) arguments[0]);
                                    return null;

                                case "removeBundleListener":
                                    bundleListeners.remove(arguments[0]);
                                    return null;

                                case "addServiceListener":
                                    if (!tracker) {
                                        serviceListeners.add((ServiceListener) arguments[0]);
                                    }
                                    return null;

                                case "removeServiceListener":
                                    serviceListeners.remove(arguments[0]);
                                    return null;

                                default:
                                    return null;
                            }
                        });
        ExecutorService executorService =
                proxy(
                        ExecutorService.class,
                        (proxy, method, arguments) -> {
                            assertEquals("execute", method.getName());
                            if (rejectTasks) {
                                throw new RejectedExecutionException();
                            }

                            return null;
                        });

        return new LogServiceImpl(context, executorService);
    }

    /** Creates a proxy that is equal only to itself. The handler gets all other calls. */
    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        InvocationHandler identityHandler =
                (proxy, method, arguments) -> {
                    switch (method.getName()) {
                        case "equals":
                            return proxy == arguments[0];

                        case "hashCode":
                            return System.identityHashCode(proxy);

                        case "toString":
                            return type.getSimpleName();

                        case "getBundleId":
                            return 1L;

                        default:
                            return handler.invoke(proxy, method, arguments);
                    }
                };
        ClassLoader loader = LogServiceImplEventsTest.class.getClassLoader();
        Object proxy = Proxy.newProxyInstance(loader, new Class<?>[] {type}, identityHandler);

        return type.cast(proxy);
    }

    /** The exception of a bundle context method that fails. The message is the method name. */
    private static class FailureException extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        FailureException(String message) {
            super(message);
        }
    }
}
