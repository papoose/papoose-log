// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log.util;

import org.osgi.framework.BundleContext;
import org.osgi.service.event.Event;
import org.osgi.service.event.EventAdmin;
import org.osgi.util.tracker.ServiceTracker;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * An {@link EventAdmin} that sends each event to every tracked Event Admin service. If the tracker
 * tracks no Event Admin service, a post or a send does nothing.
 */
public class EventAdminTracker extends ServiceTracker implements EventAdmin {
    private static final String CLASS_NAME = EventAdminTracker.class.getName();
    private static final Logger LOGGER = Logger.getLogger(CLASS_NAME);

    /**
     * Creates a tracker for Event Admin services. Call {@code open()} before the tracker sends
     * events.
     *
     * @param context the bundle context that tracks the Event Admin services
     */
    public EventAdminTracker(BundleContext context) {
        super(context, EventAdmin.class.getName(), null);
    }

    /**
     * Posts an event to every tracked Event Admin service. If a service throws an exception or an
     * {@link Error}, this method logs a warning. It then continues with the next service.
     *
     * @param event the event
     */
    @Override
    public void postEvent(Event event) {
        for (Object service : getEventAdminServices()) {
            try {
                ((EventAdmin) service).postEvent(event);
            } catch (RuntimeException | Error e) {
                // An Event Admin service can stop during the call.
                LOGGER.log(Level.WARNING, "Event Admin service threw exception", e);
            }
        }
    }

    @Override
    public void sendEvent(Event event) {
        for (Object service : getEventAdminServices()) {
            ((EventAdmin) service).sendEvent(event);
        }
    }

    private static final Object[] EMPTY = new Object[0];

    private Object[] getEventAdminServices() {
        Object[] services = getServices();

        if (services == null) {
            services = EMPTY;
        }

        return services;
    }
}
