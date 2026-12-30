// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import org.osgi.framework.AllServiceListener;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleEvent;
import org.osgi.framework.BundleListener;
import org.osgi.framework.FrameworkEvent;
import org.osgi.framework.FrameworkListener;
import org.osgi.framework.ServiceEvent;

/**
 * Gives the framework, bundle and service events of a bundle context to a {@link LogServiceImpl}.
 * The service events are the events of all services, not only of the services that the bundle can
 * use.
 */
class FrameworkEventSource {
    private final BundleContext context;
    private final LogServiceImpl logService;

    /** The listener of the last {@link #open()}, or {@code null}. */
    private volatile EventListener current;

    FrameworkEventSource(BundleContext context, LogServiceImpl logService) {
        assert context != null;
        assert logService != null;

        this.context = context;
        this.logService = logService;
    }

    /**
     * Adds the framework, bundle and service listeners. If this method throws an exception, the
     * caller must call {@link #close(Throwable)}.
     */
    void open() {
        EventListener listener = new EventListener();
        current = listener;

        context.addFrameworkListener(listener);
        context.addBundleListener(listener);
        context.addServiceListener(listener);
    }

    /**
     * Removes the framework, bundle and service listeners. Each removal is a step. If a step throws
     * an exception, this method still does the other steps. If there are no listeners, this method
     * does nothing.
     *
     * <p>The log service gets no event that the framework delivers after this call, even if the
     * event occurred before the call.
     *
     * @param failure the first exception of the earlier steps, or {@code null}
     * @return the first exception of all steps until now, or {@code null}
     */
    Throwable close(Throwable failure) {
        EventListener listener = current;
        if (listener == null) {
            return failure;
        }

        listener.active = false;
        current = null;

        Throwable first = StopSteps.run(() -> context.removeServiceListener(listener), failure);
        first = StopSteps.run(() -> context.removeBundleListener(listener), first);
        first = StopSteps.run(() -> context.removeFrameworkListener(listener), first);

        return first;
    }

    /** The listener of one {@link #open()}. */
    private class EventListener implements AllServiceListener, BundleListener, FrameworkListener {
        /** If the value is {@code false}, the listener ignores each event. */
        private volatile boolean active = true;

        @Override
        public void frameworkEvent(FrameworkEvent event) {
            if (active) {
                logService.frameworkEvent(event);
            }
        }

        @Override
        public void bundleChanged(BundleEvent event) {
            if (active) {
                logService.bundleChanged(event);
            }
        }

        @Override
        public void serviceChanged(ServiceEvent event) {
            if (active) {
                logService.serviceChanged(event);
            }
        }
    }
}
