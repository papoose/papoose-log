// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleEvent;
import org.osgi.framework.BundleListener;
import org.osgi.framework.Constants;
import org.osgi.framework.FrameworkEvent;
import org.osgi.framework.FrameworkListener;
import org.osgi.framework.ServiceEvent;
import org.osgi.framework.ServiceListener;
import org.osgi.framework.ServiceReference;
import org.osgi.service.event.Event;
import org.osgi.service.log.LogEntry;
import org.osgi.service.log.LogListener;
import org.osgi.service.log.LogService;
import org.papoose.log.util.EventAdminTracker;
import org.papoose.log.util.LogListenerHolder;
import org.papoose.log.util.SerialExecutor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * A log service that keeps the most recent log entries in memory and sends each new entry to the
 * log listeners.
 *
 * <p>A direct call to a {@code log} method of this class does not identify the calling bundle. The
 * log entry of such a call has no bundle.
 *
 * <p>This class is also a bundle, service and framework listener. It logs each event that it
 * receives.
 */
public class LogServiceImpl
        implements LogService, BundleListener, ServiceListener, FrameworkListener {
    private static final String CLASS_NAME = LogServiceImpl.class.getName();
    private static final Logger LOGGER = Logger.getLogger(CLASS_NAME);
    private final List<LogListenerHolder> listeners = new CopyOnWriteArrayList<>();
    private final Object logLock = new Object();
    private final LinkedList<LogEntry> log = new LinkedList<>();
    private final ExecutorService executorService;
    private final EventAdminTracker eventAdmin;
    private int limit = 1000;

    /**
     * Create an instance of a log service that implements both the <code>LogService</code> and
     * <code>LogReaderService</code>.
     *
     * <p>The default log limit is 1000.
     *
     * @param context the bundle context to use to search for event admins
     * @param executorService the executor service used to deliver log entries to log listeners
     */
    public LogServiceImpl(BundleContext context, ExecutorService executorService) {
        if (context == null) {
            throw new IllegalArgumentException("Bundle context is null");
        }
        if (executorService == null) {
            throw new IllegalArgumentException("Executor service is null");
        }

        this.executorService = executorService;
        this.eventAdmin = new EventAdminTracker(context);
    }

    /**
     * Use this method to set the maximum number of log entries kept in the log service.
     *
     * @param limit the maximum number of log entries kept in the log service
     */
    public void setLimit(int limit) {
        this.limit = limit;
    }

    /** Start this logging service. */
    public void start() {
        eventAdmin.open();
    }

    /** Stop this logging service. */
    public void stop() {
        eventAdmin.close();
    }

    /** {@inheritDoc} */
    public void log(int level, String message) {
        log(level, message, null);
    }

    /** {@inheritDoc} */
    public void log(int level, String message, Throwable exception) {
        log(null, null, level, message, exception);
    }

    /** {@inheritDoc} */
    public void log(ServiceReference sr, int level, String message) {
        log(sr, level, message, null);
    }

    /** {@inheritDoc} */
    public void log(ServiceReference sr, int level, String message, Throwable exception) {
        log(null, sr, level, message, exception);
    }

    /**
     * Adds an entry to the log. Sends the entry to the log listeners and to the Event Admin
     * services.
     *
     * @param bundle the bundle that creates the entry, or {@code null} if it is unknown
     * @param sr the service reference of the entry, or {@code null}
     * @param level the log level. Each value is permitted.
     * @param message the log message, or {@code null}
     * @param exception the exception of the entry, or {@code null}
     */
    void log(Bundle bundle, ServiceReference sr, int level, String message, Throwable exception) {
        LogEntryImpl entry = new LogEntryImpl(bundle, sr, level, message, exception);

        insert(entry);
        broadcast(entry);
    }

    /** {@inheritDoc} */
    void addLogListener(LogListener listener) {
        if (listener == null) {
            return;
        }
        listeners.add(new LogListenerHolder(listener, new SerialExecutor(executorService)));
    }

    /** {@inheritDoc} */
    void removeLogListener(LogListener listener) {
        if (listener == null) {
            return;
        }
        listeners.remove(new LogListenerHolder(listener));
    }

    /** {@inheritDoc} */
    Enumeration<LogEntry> getLog() {
        synchronized (logLock) {
            Enumeration<LogEntry> enumeration =
                    new Enumeration<LogEntry>() {
                        private final Iterator<LogEntry> iterator = log.iterator();

                        public boolean hasMoreElements() {
                            return iterator.hasNext();
                        }

                        public LogEntry nextElement() {
                            return iterator.next();
                        }
                    };

            return enumeration;
        }
    }

    /** {@inheritDoc} */
    public void bundleChanged(BundleEvent event) {
        String message = null;
        switch (event.getType()) {
            case BundleEvent.INSTALLED:
                message = "BundleEvent INSTALLED";
                break;

            case BundleEvent.STARTED:
                message = "BundleEvent STARTED";
                break;

            case BundleEvent.STOPPED:
                message = "BundleEvent STOPPED";
                break;

            case BundleEvent.UPDATED:
                message = "BundleEvent UPDATED";
                break;

            case BundleEvent.UNINSTALLED:
                message = "BundleEvent UNINSTALLED";
                break;

            case BundleEvent.RESOLVED:
                message = "BundleEvent RESOLVED";
                break;

            case BundleEvent.UNRESOLVED:
                message = "BundleEvent UNRESOLVED";
                break;
            default:
                break;
        }

        insert(new LogEntryImpl(event.getBundle(), null, LogService.LOG_INFO, message, null));
    }

    /** {@inheritDoc} */
    public void serviceChanged(ServiceEvent event) {
        int type = event.getType();
        String message = null;
        switch (type) {
            case ServiceEvent.REGISTERED:
                message = "ServiceEvent REGISTERED";
                break;

            case ServiceEvent.MODIFIED:
                message = "ServiceEvent MODIFIED";
                break;

            case ServiceEvent.UNREGISTERING:
                message = "ServiceEvent UNREGISTERING";
                break;
            default:
                break;
        }

        ServiceReference reference = event.getServiceReference();

        insert(
                new LogEntryImpl(
                        reference.getBundle(),
                        reference,
                        type == ServiceEvent.MODIFIED ? LogService.LOG_DEBUG : LogService.LOG_INFO,
                        message,
                        null));
    }

    /** {@inheritDoc} */
    public void frameworkEvent(FrameworkEvent event) {
        int type = event.getType();
        String message = null;
        switch (type) {
            case FrameworkEvent.STARTED:
                message = "FrameworkEvent STARTED";
                break;

            case FrameworkEvent.ERROR:
                message = "FrameworkEvent ERROR";
                break;

            case FrameworkEvent.PACKAGES_REFRESHED:
                message = "FrameworkEvent PACKAGES_REFRESHED";
                break;

            case FrameworkEvent.STARTLEVEL_CHANGED:
                message = "FrameworkEvent STARTLEVEL_CHANGED";
                break;

            case FrameworkEvent.WARNING:
                message = "FrameworkEvent WARNING";
                break;

            case FrameworkEvent.INFO:
                message = "FrameworkEvent INFO";
                break;
            default:
                break;
        }

        insert(
                new LogEntryImpl(
                        event.getBundle(),
                        null,
                        type == FrameworkEvent.ERROR ? LogService.LOG_ERROR : LogService.LOG_INFO,
                        message,
                        event.getThrowable()));
    }

    /**
     * Insert a log entry into the log. Make sure that the log does not exceed the limit.
     *
     * @param entry the log entry to be inserted into the log
     */
    private void insert(final LogEntry entry) {
        synchronized (logLock) {
            log.addFirst(entry);
            while (log.size() > limit) {
                log.removeLast();
            }
        }

        for (LogListenerHolder holder : listeners) {
            final LogListener listener = holder.getListener();
            holder.getExecutor().execute(() -> listener.logged(entry));
        }
    }

    /**
     * Log events must be delivered by the Log Service implementation to the Event Admin service (if
     * present) asynchronously.
     *
     * <p>The topic of a log event is <code>org/osgi/service/log/LogEntry/</code> and one of these
     * names: <code>LOG_ERROR</code>, <code>LOG_WARNING</code>, <code>LOG_INFO</code>, <code>
     * LOG_DEBUG</code> or <code>LOG_OTHER</code>. The name is <code>LOG_OTHER</code> if the log
     * level is not one of the levels of {@link LogService}.
     *
     * <p>The properties of a log event are:
     *
     * <ol>
     *   <li>bundle.id – (Long) The source bundle's id.
     *   <li>bundle.symbolicName – (String) The source bundle's symbolic name. Only set if not null.
     *   <li>bundle – (Bundle) The source bundle.
     *   <li>log.level – (Integer) The log level.
     *   <li>message – (String) The log message. Only set if not null.
     *   <li>timestamp – (Long) The log entry's timestamp.
     *   <li>log.entry – (LogEntry) The LogEntry object.
     * </ol>
     *
     * If the log entry has an associated Exception:
     *
     * <ol>
     *   <li>exception.class – (String) The fully-qualified class name of the attached exception.
     *       Only set if the getExceptionmethod returns a non-null value.
     *   <li>exception.message – (String) The message of the attached Exception. Only set if the
     *       Exception message is not null.
     *   <li>exception – (Throwable) The Exception returned by the getException method.
     * </ol>
     *
     * If the getServiceReference method returns a non-null value:
     *
     * <ol>
     *   <li>service – (ServiceReference) The result of the getServiceReference method.
     *   <li>service.id – (Long) The id of the service. Only set if not null.
     *   <li>service.pid – (String or List) The service's persistent identity. If the service.pid
     *       service property is a String[] or a Collection, the value is a new List with the same
     *       elements. Not set if the service property is null or has a different type. Not set if
     *       the copy of a Collection fails.
     *   <li>service.objectClass – (String[]) The object class of the service object. Only set if
     *       not null.
     * </ol>
     *
     * @param entry the log entry to be mapped to an event and delivered via the Event Admin service
     */
    private void broadcast(final LogEntry entry) {
        if (eventAdmin.size() == 0) {
            return;
        }

        String code;
        switch (entry.getLevel()) {
            case LogService.LOG_ERROR:
                code = "LOG_ERROR";
                break;

            case LogService.LOG_WARNING:
                code = "LOG_WARNING";
                break;

            case LogService.LOG_INFO:
                code = "LOG_INFO";
                break;

            case LogService.LOG_DEBUG:
                code = "LOG_DEBUG";
                break;

            default:
                code = "LOG_OTHER";
                break;
        }

        Map<String, Object> map = new HashMap<>();

        Bundle bundle = entry.getBundle();
        if (bundle != null) {
            map.put("bundle.id", bundle.getBundleId());
            map.put("bundle", bundle);
            putIfNotNull(map, "bundle.symbolicName", bundle.getSymbolicName());
        }

        map.put("log.level", entry.getLevel());
        putIfNotNull(map, "message", entry.getMessage());
        map.put("timestamp", entry.getTime());
        map.put("log.entry", entry);

        Throwable exception = entry.getException();
        if (exception != null) {
            map.put("exception.class", exception.getClass().getName());
            putIfNotNull(map, "exception.message", exception.getMessage());
            map.put("exception", exception);
        }

        ServiceReference reference = entry.getServiceReference();
        if (reference != null) {
            Object serviceId = reference.getProperty(Constants.SERVICE_ID);
            Object pid = copyPid(reference);
            Object objectClass = reference.getProperty(Constants.OBJECTCLASS);

            map.put("service", reference);
            putIfNotNull(map, "service.id", serviceId);
            putIfNotNull(map, "service.pid", pid);
            putIfNotNull(map, "service.objectClass", objectClass);
        }

        eventAdmin.postEvent(new Event("org/osgi/service/log/LogEntry/" + code, map));
    }

    /**
     * Returns the persistent identity of a service. Copies an array or a collection into a new
     * list.
     *
     * @param reference the reference of the service
     * @return a {@code String} or a list, or {@code null} if the service has no usable persistent
     *     identity
     */
    private static Object copyPid(ServiceReference reference) {
        Object pid = reference.getProperty(Constants.SERVICE_PID);
        if (pid instanceof String) {
            return pid;
        }
        if (pid instanceof String[]) {
            return new ArrayList<>(Arrays.asList((String[]) pid));
        }
        if (pid instanceof Collection) {
            try {
                return new ArrayList<>((Collection<?>) pid);
            } catch (RuntimeException e) {
                // The service owner can change the collection during the copy.
                LOGGER.log(Level.WARNING, "Unable to copy the service.pid of " + reference, e);
            }
        }

        return null;
    }

    private static void putIfNotNull(Map<String, Object> map, String name, Object value) {
        if (value != null) {
            map.put(name, value);
        }
    }
}
