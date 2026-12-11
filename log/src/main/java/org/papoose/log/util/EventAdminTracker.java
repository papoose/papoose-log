// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log.util;

import org.osgi.framework.BundleContext;
import org.osgi.service.event.Event;
import org.osgi.service.event.EventAdmin;
import org.osgi.util.tracker.ServiceTracker;

/**
 * An {@link EventAdmin} that sends each event to every tracked Event Admin service. If the tracker
 * tracks no Event Admin service, a post or a send does nothing.
 */
public class EventAdminTracker extends ServiceTracker implements EventAdmin {
    /**
     * Creates a tracker for Event Admin services. Call {@code open()} before the tracker sends
     * events.
     *
     * @param context the bundle context that tracks the Event Admin services
     */
    public EventAdminTracker(BundleContext context) {
        super(context, EventAdmin.class.getName(), null);
    }

    @Override
    public void postEvent(Event event) {
        for (EventAdmin service : getEventAdminServices()) {
            service.postEvent(event);
        }
    }

    @Override
    public void sendEvent(Event event) {
        for (EventAdmin service : getEventAdminServices()) {
            service.sendEvent(event);
        }
    }

    private static final EventAdmin[] EMPTY = new EventAdmin[0];

    private EventAdmin[] getEventAdminServices() {
        EventAdmin[] services = (EventAdmin[]) getServices();

        if (services == null) {
            services = EMPTY;
        }

        return services;
    }
}
