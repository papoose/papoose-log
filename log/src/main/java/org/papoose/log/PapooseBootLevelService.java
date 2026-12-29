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
     * @param papoose the framework that supplies the properties and the system bundle context
     * @throws IllegalArgumentException if {@code papoose} is {@code null}
     */
    public void start(Papoose papoose) {
        if (papoose == null) {
            throw new IllegalArgumentException("Papoose instance is null");
        }

        if (logService != null) {
            LOGGER.log(Level.WARNING, "Log service already started");
            return;
        }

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
                bundleContext.registerService(LogService.class.getName(), logService, null);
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
     */
    public void stop() {
        if (logService == null) {
            LOGGER.log(Level.WARNING, "Log service already stopped");
            return;
        }

        logServiceRegistration.unregister();
        logServiceRegistration = null;
        logReaderServiceRegistration.unregister();
        logReaderServiceRegistration = null;

        logService.stop();
        logService = null;

        if (ownExecutor != null) {
            endIdleThreads(ownExecutor);
            ownExecutor = null;
        }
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
