// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Constants;
import org.osgi.framework.ServiceEvent;
import org.osgi.framework.ServiceListener;
import org.osgi.framework.ServiceReference;
import org.osgi.service.event.Event;
import org.osgi.service.event.EventAdmin;
import org.osgi.service.event.EventConstants;
import org.osgi.service.log.LogEntry;
import org.osgi.service.log.LogService;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/** Tests the events that {@link LogServiceImpl} gives to the Event Admin services. */
public class LogServiceImplTest {
    private static final String TOPIC_PREFIX = "org/osgi/service/log/LogEntry/";
    private static final Set<String> ENTRY_PROPERTIES =
            names(EventConstants.EVENT_TOPIC, "log.level", "message", "timestamp", "log.entry");

    private final Map<ServiceReference, EventAdmin> eventAdmins = new LinkedHashMap<>();
    private final List<Event> events = new ArrayList<>();
    private final LogServiceImpl logService = createLogService();
    private ServiceListener serviceListener;

    @Test
    public void testEventAdminGetsOneEventForEachEntry() {
        register(events::add);
        logService.start();

        logService.log(LogService.LOG_ERROR, "a");
        logService.log(LogService.LOG_WARNING, "b");
        logService.log(LogService.LOG_INFO, "c");
        logService.log(LogService.LOG_DEBUG, "d");
        logService.log(5, "e");

        List<String> topics = new ArrayList<>();
        List<Object> messages = new ArrayList<>();
        for (Event event : events) {
            topics.add(event.getTopic());
            messages.add(event.getProperty("message"));
        }
        assertEquals(
                Arrays.asList(
                        TOPIC_PREFIX + "LOG_ERROR",
                        TOPIC_PREFIX + "LOG_WARNING",
                        TOPIC_PREFIX + "LOG_INFO",
                        TOPIC_PREFIX + "LOG_DEBUG",
                        TOPIC_PREFIX + "LOG_OTHER"),
                topics);
        assertEquals(Arrays.asList("a", "b", "c", "d", "e"), messages);
    }

    @Test
    public void testEventHasPropertiesOfEntry() {
        register(events::add);
        logService.start();

        logService.log(LogService.LOG_INFO, "a");

        Event event = onlyEvent();
        LogEntry entry = logService.getLog().nextElement();
        assertEquals(ENTRY_PROPERTIES, propertyNames(event));
        assertEquals(LogService.LOG_INFO, event.getProperty("log.level"));
        assertEquals("a", event.getProperty("message"));
        assertEquals(entry.getTime(), event.getProperty("timestamp"));
        assertSame(entry, event.getProperty("log.entry"));
    }

    @Test
    public void testEventHasPropertiesOfCallingBundle() {
        register(events::add);
        logService.start();
        Bundle caller = bundle(7, "c");

        serviceOf(caller).log(-12, "a");

        Event event = onlyEvent();
        assertEquals(TOPIC_PREFIX + "LOG_OTHER", event.getTopic());
        assertEquals(
                entryPropertiesAnd("bundle.id", "bundle.symbolicName", "bundle"),
                propertyNames(event));
        assertEquals(7L, event.getProperty("bundle.id"));
        assertEquals("c", event.getProperty("bundle.symbolicName"));
        assertSame(caller, event.getProperty("bundle"));
        assertEquals(-12, event.getProperty("log.level"));
    }

    @Test
    public void testEventHasPropertiesOfException() {
        register(events::add);
        logService.start();
        Exception exception = new IllegalStateException("b");

        logService.log(LogService.LOG_ERROR, "a", exception);

        Event event = onlyEvent();
        assertEquals(
                entryPropertiesAnd("exception.class", "exception.message", "exception"),
                propertyNames(event));
        assertEquals("java.lang.IllegalStateException", event.getProperty("exception.class"));
        assertEquals("b", event.getProperty("exception.message"));
        assertSame(exception, event.getProperty("exception"));
    }

    @Test
    public void testEventHasPropertiesOfService() {
        register(events::add);
        logService.start();
        Bundle caller = bundle(7, "c");
        Bundle owner = bundle(9, "f");
        String[] objectClass = {"d"};
        Map<String, Object> properties = new HashMap<>();
        properties.put(Constants.SERVICE_ID, 8L);
        properties.put(Constants.SERVICE_PID, "e");
        properties.put(Constants.OBJECTCLASS, objectClass);
        ServiceReference reference = reference(owner, properties);

        serviceOf(caller).log(reference, LogService.LOG_INFO, "a");

        Event event = onlyEvent();
        assertEquals(
                entryPropertiesAnd(
                        "bundle.id",
                        "bundle.symbolicName",
                        "bundle",
                        "service",
                        "service.id",
                        "service.pid",
                        "service.objectClass"),
                propertyNames(event));
        assertEquals(7L, event.getProperty("bundle.id"));
        assertEquals("c", event.getProperty("bundle.symbolicName"));
        assertSame(caller, event.getProperty("bundle"));
        assertSame(reference, event.getProperty("service"));
        assertEquals(8L, event.getProperty("service.id"));
        assertEquals("e", event.getProperty("service.pid"));
        assertArrayEquals(objectClass, (String[]) event.getProperty("service.objectClass"));
    }

    @Test
    public void testArrayPidIsCopied() {
        String[] pids = {"b", "c"};

        Event event = logWithPid(pids);
        pids[0] = "d";

        assertEquals(Arrays.asList("b", "c"), event.getProperty("service.pid"));
    }

    @Test
    public void testCollectionPidIsCopied() {
        List<String> pids = new ArrayList<>(Arrays.asList("b", "c"));

        Event event = logWithPid(pids);
        pids.clear();

        assertEquals(Arrays.asList("b", "c"), event.getProperty("service.pid"));
    }

    @Test
    public void testEventHasNoPidIfCopyFails() {
        List<String> pids =
                new ArrayList<String>() {
                    @Override
                    public Object[] toArray() {
                        throw new ConcurrentModificationException();
                    }
                };

        Event event = logWithPid(pids);

        assertFalse(propertyNames(event).contains("service.pid"));
        assertEquals("a", event.getProperty("message"));
    }

    @Test
    public void testEventHasNoPidOfDifferentType() {
        Event event = logWithPid(9);

        assertFalse(propertyNames(event).contains("service.pid"));
        assertEquals("a", event.getProperty("message"));
    }

    @Test
    public void testEventHasNoPropertyWithNullValue() {
        register(events::add);
        logService.start();
        Bundle caller = bundle(7, null);
        Bundle owner = bundle(9, "f");
        ServiceReference reference = reference(owner, Collections.emptyMap());

        serviceOf(caller).log(reference, LogService.LOG_INFO, null, new IllegalStateException());

        Event event = onlyEvent();
        for (String name : event.getPropertyNames()) {
            assertNotNull(name, event.getProperty(name));
        }
        assertEquals(
                names(
                        EventConstants.EVENT_TOPIC,
                        "log.level",
                        "timestamp",
                        "log.entry",
                        "bundle.id",
                        "bundle",
                        "exception.class",
                        "exception",
                        "service"),
                propertyNames(event));
    }

    @Test
    public void testLogWithoutEventAdmin() {
        List<String> reads = new ArrayList<>();
        ServiceReference reference =
                proxy(
                        ServiceReference.class,
                        (proxy, method, arguments) -> {
                            if (method.getName().equals("getProperty")) {
                                reads.add((String) arguments[0]);
                            }

                            return null;
                        });
        logService.start();

        logService.log(reference, LogService.LOG_INFO, "a");

        assertEquals("a", logService.getLog().nextElement().getMessage());
        assertEquals(Collections.emptyList(), reads);
    }

    @Test
    public void testExceptionOfEventAdminDoesNotStopDelivery() {
        register(
                event -> {
                    throw new IllegalStateException();
                });
        register(events::add);
        register(
                event -> {
                    throw new AssertionError();
                });
        register(events::add);
        logService.start();

        logService.log(LogService.LOG_INFO, "a");

        assertEquals(2, events.size());
        assertEquals("a", logService.getLog().nextElement().getMessage());
    }

    @Test
    public void testEventAdminStopsBeforeDelivery() {
        ServiceReference eventAdmin = register(events::add);
        logService.start();
        ServiceReference reference =
                proxy(
                        ServiceReference.class,
                        (proxy, method, arguments) -> {
                            if (method.getName().equals("getProperty")) {
                                unregister(eventAdmin);
                            }

                            return null;
                        });

        logService.log(reference, LogService.LOG_INFO, "a");

        assertEquals(Collections.emptyList(), events);
        assertEquals("a", logService.getLog().nextElement().getMessage());
    }

    @Test
    public void testEventAdminStopsDuringDelivery() {
        List<ServiceReference> pair = new ArrayList<>();
        pair.add(register(event -> stopOther(pair.get(0), pair.get(1), event)));
        pair.add(register(event -> stopOther(pair.get(1), pair.get(0), event)));
        register(events::add);
        logService.start();

        logService.log(LogService.LOG_INFO, "a");

        assertEquals(2, events.size());
        assertEquals(2, eventAdmins.size());
    }

    /**
     * Records an event and unregisters the other service. Throws an exception if the service itself
     * is unregistered.
     */
    private void stopOther(ServiceReference self, ServiceReference other, Event event) {
        if (!eventAdmins.containsKey(self)) {
            throw new IllegalStateException();
        }

        unregister(other);
        events.add(event);
    }

    /** Logs an entry for a service that has a persistent identity. Returns the event. */
    private Event logWithPid(Object pid) {
        register(events::add);
        logService.start();
        Map<String, Object> properties = Collections.singletonMap(Constants.SERVICE_PID, pid);
        ServiceReference reference = reference(null, properties);

        logService.log(reference, LogService.LOG_INFO, "a");

        return onlyEvent();
    }

    private Event onlyEvent() {
        assertEquals(1, events.size());

        return events.get(0);
    }

    private static Set<String> propertyNames(Event event) {
        return names(event.getPropertyNames());
    }

    private static Set<String> entryPropertiesAnd(String... others) {
        Set<String> names = names(others);
        names.addAll(ENTRY_PROPERTIES);

        return names;
    }

    private static Set<String> names(String... names) {
        return new HashSet<>(Arrays.asList(names));
    }

    /** Registers an Event Admin service before the start of the log service. */
    private ServiceReference register(Consumer<Event> postEvent) {
        EventAdmin eventAdmin =
                proxy(
                        EventAdmin.class,
                        (proxy, method, arguments) -> {
                            assertEquals("postEvent", method.getName());
                            postEvent.accept((Event) arguments[0]);

                            return null;
                        });
        ServiceReference reference = reference(null, Collections.emptyMap());
        eventAdmins.put(reference, eventAdmin);

        return reference;
    }

    private void unregister(ServiceReference reference) {
        if (eventAdmins.remove(reference) != null) {
            ServiceEvent event = new ServiceEvent(ServiceEvent.UNREGISTERING, reference);
            serviceListener.serviceChanged(event);
        }
    }

    /** Creates a log service that finds the Event Admin services of this test. */
    private LogServiceImpl createLogService() {
        BundleContext context =
                proxy(
                        BundleContext.class,
                        (proxy, method, arguments) -> {
                            switch (method.getName()) {
                                case "addServiceListener":
                                    // The listener of the Event Admin tracker has a filter.
                                    if (arguments.length == 2) {
                                        serviceListener = (ServiceListener) arguments[0];
                                    }
                                    return null;

                                case "getServiceReferences":
                                    return eventAdmins.keySet().toArray(new ServiceReference[0]);

                                case "getService":
                                    return eventAdmins.get(arguments[0]);

                                case "ungetService":
                                    return true;

                                default:
                                    return null;
                            }
                        });
        ExecutorService executorService =
                proxy(ExecutorService.class, (proxy, method, arguments) -> null);

        return new LogServiceImpl(context, executorService);
    }

    /** Returns the log service of a bundle. */
    private LogService serviceOf(Bundle bundle) {
        LogServiceFactory factory = new LogServiceFactory(logService);

        return (LogService) factory.getService(bundle, null);
    }

    private static Bundle bundle(long id, String symbolicName) {
        return proxy(
                Bundle.class,
                (proxy, method, arguments) -> {
                    switch (method.getName()) {
                        case "getBundleId":
                            return id;

                        case "getSymbolicName":
                            return symbolicName;

                        default:
                            return null;
                    }
                });
    }

    private static ServiceReference reference(Bundle bundle, Map<String, Object> properties) {
        return proxy(
                ServiceReference.class,
                (proxy, method, arguments) -> {
                    switch (method.getName()) {
                        case "getBundle":
                            return bundle;

                        case "getProperty":
                            return properties.get(arguments[0]);

                        default:
                            return null;
                    }
                });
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

                        default:
                            return handler.invoke(proxy, method, arguments);
                    }
                };
        ClassLoader loader = LogServiceImplTest.class.getClassLoader();
        Object proxy = Proxy.newProxyInstance(loader, new Class<?>[] {type}, identityHandler);

        return type.cast(proxy);
    }
}
