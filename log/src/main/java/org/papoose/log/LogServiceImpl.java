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
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * A log service that keeps the most recent log entries in memory and sends each new entry to the
 * log listeners.
 *
 * <p>A direct call to a {@code log} method of this class does not identify the calling bundle. The
 * log entry of such a call has no bundle.
 *
 * <p>This class is also a bundle, service and framework listener. From {@link #start()} to {@link
 * #stop()}, it logs each framework event, bundle event and service event of the framework. The log
 * listeners get the entries of these events. The Event Admin services do not get them.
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
    private final FrameworkEventSource eventSource;
    private final AtomicBoolean started = new AtomicBoolean();
    private int limit = 1000;

    /**
     * Create an instance of a log service that implements both the <code>LogService</code> and
     * <code>LogReaderService</code>.
     *
     * <p>The default log limit is 1000.
     *
     * @param context the bundle context to use to search for event admins and to listen for events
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
        this.eventSource = new FrameworkEventSource(context, this);
    }

    /**
     * Use this method to set the maximum number of log entries kept in the log service.
     *
     * <p>This method does not remove entries. If the log has more entries than the new limit, the
     * next log entry removes the oldest ones.
     *
     * @param limit the maximum number of log entries kept in the log service. If the limit is 0,
     *     the log service keeps no entries.
     * @throws IllegalArgumentException if the limit is negative. The old limit then stays.
     */
    public void setLimit(int limit) {
        if (limit < 0) {
            throw new IllegalArgumentException("Limit is negative");
        }

        synchronized (logLock) {
            this.limit = limit;
        }
    }

    /**
     * Starts this log service. Opens the tracker of the Event Admin services and adds the
     * framework, bundle and service listeners. If the service is already started, this method does
     * nothing.
     *
     * <p>If a step throws an exception, this method removes the listeners, closes the tracker and
     * then throws that exception. The caller can then start the service again.
     *
     * <p>A start and a stop must not run at the same time.
     */
    public void start() {
        if (!started.compareAndSet(false, true)) {
            return;
        }

        try {
            eventAdmin.open();
            eventSource.open();
        } catch (RuntimeException | Error e) {
            release(e);

            throw e;
        }
    }

    /**
     * Stops this log service. Removes the framework, bundle and service listeners and closes the
     * tracker of the Event Admin services. If the service is already stopped, this method does
     * nothing.
     *
     * <p>The service does not log an event that the framework delivers after the stop, even if the
     * event occurred before the stop.
     *
     * <p>If a step of the stop throws an exception, this method still does the other steps. It then
     * throws the first exception. The later exceptions are suppressed exceptions of the first one.
     *
     * <p>A start and a stop must not run at the same time.
     */
    public void stop() {
        if (!started.get()) {
            return;
        }

        Throwable failure = release(null);

        StopSteps.throwFailure(failure);
    }

    /**
     * Removes the listeners and closes the tracker of the Event Admin services.
     *
     * @param failure the first exception of the earlier steps, or {@code null}
     * @return the first exception of all steps until now, or {@code null}
     */
    private Throwable release(Throwable failure) {
        Throwable first = eventSource.close(failure);
        first = StopSteps.run(() -> eventAdmin.close(), first);

        started.set(false);

        return first;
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

    /**
     * Adds the entry of a framework, bundle or service event to the log. Sends the entry to the log
     * listeners. The Event Admin services do not get the entry.
     *
     * <p>The framework can call this method while it registers or unregisters a service. If the
     * executor rejects the delivery to a log listener, this method logs a warning.
     *
     * @param entry the log entry of the event
     */
    private void logEvent(LogEntry entry) {
        try {
            insert(entry);
        } catch (RejectedExecutionException e) {
            LOGGER.log(Level.WARNING, "Unable to deliver log entry to log listeners", e);
        }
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

    /**
     * Returns the entries that are in the log at the time of the call. The newest entry is first. A
     * later change to the log does not change the enumeration.
     *
     * @return the log entries
     */
    Enumeration<LogEntry> getLog() {
        List<LogEntry> entries;
        synchronized (logLock) {
            entries = new ArrayList<>(log);
        }

        return Collections.enumeration(entries);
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

        logEvent(new LogEntryImpl(event.getBundle(), null, LogService.LOG_INFO, message, null));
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

        logEvent(
                new LogEntryImpl(
                        reference.getBundle(),
                        reference,
                        type == ServiceEvent.MODIFIED ? LogService.LOG_DEBUG : LogService.LOG_INFO,
                        message,
                        null));
    }

    /**
     * {@inheritDoc}
     *
     * <p>The log entry has the exception of the event only if the type of the event is {@code
     * ERROR}.
     */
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
                message = "FrameworkEvent PACKAGES REFRESHED";
                break;

            case FrameworkEvent.STARTLEVEL_CHANGED:
                message = "FrameworkEvent STARTLEVEL CHANGED";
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

        logEvent(
                new LogEntryImpl(
                        event.getBundle(),
                        null,
                        type == FrameworkEvent.ERROR ? LogService.LOG_ERROR : LogService.LOG_INFO,
                        message,
                        type == FrameworkEvent.ERROR ? event.getThrowable() : null));
    }

    /**
     * Insert a log entry into the log. Make sure that the log does not exceed the limit. Send the
     * entry to each log listener.
     *
     * <p>If the delivery to a log listener throws an unchecked exception, the other log listeners
     * still get the entry. This method then throws the first exception. The later exceptions are
     * suppressed exceptions of the first one.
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

        Throwable failure = null;
        for (LogListenerHolder holder : listeners) {
            LogListener listener = holder.getListener();
            SerialExecutor executor = holder.getExecutor();
            failure = StopSteps.run(() -> executor.execute(() -> listener.logged(entry)), failure);
        }

        StopSteps.throwFailure(failure);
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
