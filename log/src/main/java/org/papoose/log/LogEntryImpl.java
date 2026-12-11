// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import org.osgi.framework.Bundle;
import org.osgi.framework.ServiceReference;
import org.osgi.service.log.LogEntry;

/** A log entry. The time of the entry is the time of its creation. */
class LogEntryImpl implements LogEntry {
    private final Bundle bundle;
    private final ServiceReference serviceReference;
    private final int level;
    private final String message;
    private final Throwable exception;
    private final long time = System.currentTimeMillis();

    LogEntryImpl(
            Bundle bundle,
            ServiceReference serviceReference,
            int level,
            String message,
            Throwable exception) {
        assert level > 0;

        this.bundle = bundle;
        this.serviceReference = serviceReference;
        this.level = level;
        this.message = message;
        this.exception = exception;
    }

    public long getTime() {
        return time;
    }

    public Bundle getBundle() {
        return bundle;
    }

    public ServiceReference getServiceReference() {
        return serviceReference;
    }

    public int getLevel() {
        return level;
    }

    public String getMessage() {
        return message;
    }

    public Throwable getException() {
        return exception;
    }
}
