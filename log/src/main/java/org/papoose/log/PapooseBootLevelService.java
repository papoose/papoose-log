// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;
import org.osgi.service.log.LogReaderService;
import org.osgi.service.log.LogService;
import org.papoose.core.Papoose;
import org.papoose.log.util.Util;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Starts and stops the log service and the log reader service of a Papoose framework.
 *
 * <p>The framework properties that this class reads have the names of the constants in this class.
 */
public class PapooseBootLevelService {
    private static final String CLASS_NAME = PapooseBootLevelService.class.getName();

    /**
     * If this framework property has a value, the log service uses the executor service of the
     * framework. The log service then ignores the pool size, keep alive and time unit properties.
     * The value itself has no effect.
     */
    public static final String LOG_SERVICE_USE_PAPOOSE_THREAD_POOL =
            CLASS_NAME + ".usePapooseThreadPool";

    /**
     * The framework property for the core size of the thread pool that calls log listeners. The
     * default is 1.
     */
    public static final String LOG_SERVICE_CORE_POOL_SIZE = CLASS_NAME + ".corePoolSize";

    /**
     * The framework property for the maximum size of the thread pool that calls log listeners. The
     * default is 5.
     */
    public static final String LOG_SERVICE_MAX_POOL_SIZE = CLASS_NAME + ".maximumPoolSize";

    /**
     * The framework property for the keep alive time of idle threads in the thread pool that calls
     * log listeners. The default is 1.
     */
    public static final String LOG_SERVICE_KEEP_ALIVE_TIME = CLASS_NAME + ".keepAliveTime";

    /**
     * The framework property for the unit of the keep alive time. The value is the name of a {@link
     * TimeUnit} constant. The default is {@code SECONDS}.
     */
    public static final String LOG_SERVICE_TIME_UNIT = CLASS_NAME + ".timeUnit";

    private static final Logger LOGGER = Logger.getLogger(CLASS_NAME);

    /** The value is {@code true} while a start or a stop runs. */
    private final AtomicBoolean changing = new AtomicBoolean();

    private volatile LogServiceImpl logService;
    private volatile ServiceRegistration logServiceRegistration;
    private volatile ServiceRegistration logReaderServiceRegistration;

    /**
     * The pool that calls the log listeners, or {@code null} if it is the pool of the framework.
     */
    private volatile ThreadPoolExecutor ownExecutor;

    /**
     * Creates the log service and the log reader service, and registers them in the system bundle
     * context. If the services are already started, this method logs a warning and does nothing.
     *
     * <p>The log service then logs each framework, bundle and service event until the stop. This
     * includes the service events of its own services.
     *
     * <p>If a different start or stop runs, this method logs a warning and does nothing.
     *
     * <p>If the start throws an exception, this method first unregisters and stops the services
     * that it started. The caller can then start the services again. If the framework registers a
     * service but throws an exception from the registration, that service stays registered.
     *
     * @param papoose the framework that supplies the properties and the system bundle context
     * @throws IllegalArgumentException if {@code papoose} is {@code null}
     */
    public void start(Papoose papoose) {
        if (papoose == null) {
            throw new IllegalArgumentException("Papoose instance is null");
        }

        if (!changing.compareAndSet(false, true)) {
            LOGGER.log(Level.WARNING, "Log service is starting or stopping");
            return;
        }

        try {
            doStart(papoose);
        } finally {
            changing.set(false);
        }
    }

    private void doStart(Papoose papoose) {
        if (logService != null) {
            LOGGER.log(Level.WARNING, "Log service already started");
            return;
        }

        try {
            startServices(papoose);
        } catch (RuntimeException | Error e) {
            release(e);

            throw e;
        }
    }

    private void startServices(Papoose papoose) {
        ExecutorService executor;

        if (papoose.getProperty(LOG_SERVICE_USE_PAPOOSE_THREAD_POOL) != null) {
            LOGGER.finest("Using Papoose's thread pool");

            executor = papoose.getExecutorService();
        } else {
            int corePoolSize = Util.parseInt(papoose.getProperty(LOG_SERVICE_CORE_POOL_SIZE), 1);
            int maximumPoolSize = Util.parseInt(papoose.getProperty(LOG_SERVICE_MAX_POOL_SIZE), 5);
            int keepAliveTime = Util.parseInt(papoose.getProperty(LOG_SERVICE_KEEP_ALIVE_TIME), 1);
            TimeUnit unit =
                    Util.parseTimeUnit(
                            papoose.getProperty(LOG_SERVICE_TIME_UNIT), TimeUnit.SECONDS);

            if (LOGGER.isLoggable(Level.FINEST)) {
                LOGGER.finest("Creating own thread pool");
                LOGGER.finest("corePoolSize: " + corePoolSize);
                LOGGER.finest("maximumPoolSize: " + maximumPoolSize);
                LOGGER.finest("keepAliveTime: " + keepAliveTime);
                LOGGER.finest("unit: " + unit);
            }

            ownExecutor =
                    new ThreadPoolExecutor(
                            corePoolSize,
                            maximumPoolSize,
                            keepAliveTime,
                            unit,
                            new LinkedBlockingQueue<>());
            executor = ownExecutor;
        }

        BundleContext bundleContext = papoose.getSystemBundleContext();

        logService = new LogServiceImpl(bundleContext, executor);

        logService.start();

        logServiceRegistration =
                bundleContext.registerService(
                        LogService.class.getName(), new LogServiceFactory(logService), null);
        logReaderServiceRegistration =
                bundleContext.registerService(
                        LogReaderService.class.getName(),
                        new LogReaderServiceImpl(logService),
                        null);
    }

    /**
     * Unregisters and stops the log service and the log reader service. If the services are already
     * stopped, this method logs a warning and does nothing.
     *
     * <p>The log service still delivers the log entries that it accepted before the stop. The
     * threads that this class created end when they are idle. This method does not wait for them.
     *
     * <p>If a different start or stop runs, this method logs a warning and does nothing.
     *
     * <p>If a step of the stop throws an exception, this method still does the other steps. It then
     * throws the first exception. The later exceptions are suppressed exceptions of the first one.
     * The caller can then start the services again.
     *
     * @throws IllegalStateException if other code unregistered one of the services before the stop
     */
    public void stop() {
        if (!changing.compareAndSet(false, true)) {
            LOGGER.log(Level.WARNING, "Log service is starting or stopping");
            return;
        }

        try {
            doStop();
        } finally {
            changing.set(false);
        }
    }

    private void doStop() {
        if (logService == null) {
            LOGGER.log(Level.WARNING, "Log service already stopped");
            return;
        }

        Throwable failure = release(null);

        StopSteps.throwFailure(failure);
    }

    /**
     * Unregisters and stops the services that exist, and lets the threads of the own pool end.
     *
     * @param failure the first exception of the earlier steps, or {@code null}
     * @return the first exception of all steps until now, or {@code null}
     */
    private Throwable release(Throwable failure) {
        LogServiceImpl service = logService;
        ServiceRegistration serviceRegistration = logServiceRegistration;
        ServiceRegistration readerServiceRegistration = logReaderServiceRegistration;
        ThreadPoolExecutor executor = ownExecutor;

        Throwable first = failure;
        if (serviceRegistration != null) {
            first = StopSteps.run(() -> serviceRegistration.unregister(), first);
        }
        if (readerServiceRegistration != null) {
            first = StopSteps.run(() -> readerServiceRegistration.unregister(), first);
        }
        if (service != null) {
            first = StopSteps.run(() -> service.stop(), first);
        }

        logServiceRegistration = null;
        logReaderServiceRegistration = null;
        ownExecutor = null;
        logService = null;

        if (executor != null) {
            endIdleThreads(executor);
        }

        return first;
    }

    /**
     * Lets each thread of a pool end after it is idle for one second. The pool still accepts tasks.
     * A log listener can have log entries in its queue.
     */
    private static void endIdleThreads(ThreadPoolExecutor executor) {
        executor.setKeepAliveTime(1, TimeUnit.SECONDS);
        executor.allowCoreThreadTimeOut(true);
    }
}
