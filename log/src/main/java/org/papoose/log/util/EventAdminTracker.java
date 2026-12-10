// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log.util;

import org.osgi.framework.BundleContext;
import org.osgi.service.event.Event;
import org.osgi.service.event.EventAdmin;
import org.osgi.util.tracker.ServiceTracker;


/**
 * @version $Revision: $ $Date: $
 */
public class EventAdminTracker extends ServiceTracker implements EventAdmin
{
    public EventAdminTracker(BundleContext context)
    {
        super(context, EventAdmin.class.getName(), null);
    }

    public void postEvent(Event event)
    {
        for (EventAdmin service : getEventAdminServices())
        {
            service.postEvent(event);
        }
    }

    public void sendEvent(Event event)
    {
        for (EventAdmin service : getEventAdminServices())
        {
            service.sendEvent(event);
        }
    }

    private final static EventAdmin[] EMPTY = new EventAdmin[0];

    private EventAdmin[] getEventAdminServices()
    {
        EventAdmin[] services = (EventAdmin[]) getServices();

        if (services == null) services = EMPTY;

        return services;
    }
}
