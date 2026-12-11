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

import java.util.Enumeration;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;

/**
 * A log service that keeps the most recent log entries in memory and sends each new entry to the
 * log listeners.
 *
 * <p>This class is also a bundle, service and framework listener. It logs each event that it
 * receives.
 */
public class LogServiceImpl
        implements LogService, BundleListener, ServiceListener, FrameworkListener {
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
        LogEntryImpl entry = new LogEntryImpl(null, null, level, message, exception);

        insert(entry);
        broadcast(entry);
    }

    /** {@inheritDoc} */
    public void log(ServiceReference sr, int level, String message) {
        log(sr, level, message, null);
    }

    /** {@inheritDoc} */
    public void log(ServiceReference sr, int level, String message, Throwable exception) {
        LogEntryImpl entry = new LogEntryImpl(sr.getBundle(), sr, level, message, exception);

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
     * <p>The properties of a log event are:
     *
     * <ol>
     *   <li>bundle.id – (Long) The source bundle's id.
     *   <li>bundle.symbolicName – (String) The source bundle's symbolic name. Only set if not null.
     *   <li>bundle – (Bundle) The source bundle.
     *   <li>log.level – (Integer) The log level.
     *   <li>message – (String) The log message.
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
     *   <li>service.id – (Long) The id of the service.
     *   <li>service.pid – (String) The service's persistent identity. Only set if the service.pid
     *       service property is not null.
     *   <li>service.objectClass – (String[]) The object class of the service object.
     * </ol>
     *
     * @param entry the log entry to be mapped to an event and delivered via the Event Admin service
     */
    private void broadcast(final LogEntry entry) {
        if (eventAdmin.size() > 0) {
            return;
        }

        String code;
        switch (entry.getLevel()) {
            case LogService.LOG_ERROR:
                code = "ERROR";
                break;

            case LogService.LOG_WARNING:
                code = "WARNING";
                break;

            case LogService.LOG_INFO:
                code = "INFO";
                break;

            case LogService.LOG_DEBUG:
                code = "DEBUG";
                break;

            default:
                code = "OTHER";
                break;
        }

        Map<String, Object> map = new HashMap<>();

        Bundle bundle = entry.getBundle();
        if (bundle != null) {
            map.put("bundle.id", bundle.getBundleId());
            map.put("bundle", bundle);
            if (bundle.getSymbolicName() != null) {
                map.put("bundle.symbolicName", bundle.getSymbolicName());
            }
        }

        map.put("log.level", entry.getLevel());
        map.put("message", entry.getMessage());
        map.put("timestamp", entry.getTime());
        map.put("log.entry", entry);

        Throwable exception = entry.getException();
        if (exception != null) {
            map.put("exception.class", exception.getClass().getName());
            map.put("exception.message", exception.getMessage());
            map.put("exception", exception);
        }

        ServiceReference reference = entry.getServiceReference();
        if (reference != null) {
            map.put("service", reference);
            map.put("service.id", reference.getProperty(Constants.SERVICE_ID));
            if (reference.getProperty(Constants.SERVICE_PID) != null) {
                map.put("service.pid", reference.getProperty(Constants.SERVICE_PID));
            }
            map.put("service.objectClass", reference.getProperty(Constants.OBJECTCLASS));
        }

        eventAdmin.postEvent(new Event("org/osgi/service/log/LogEntry/" + code, map));
    }
}
