// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import org.osgi.framework.Bundle;
import org.osgi.framework.ServiceReference;
import org.osgi.service.log.LogService;

/**
 * The log service that one bundle uses. Each log entry that the proxy creates has that bundle.
 *
 * <p>The proxy has no closed state. After the bundle releases the service, or after the log service
 * stops, each call still adds an entry to the log. The log listeners that remain get the entry.
 * After the log service stops, the Event Admin services do not get the entry.
 */
class LogServiceProxy implements LogService {
    private final LogServiceImpl logService;
    private final Bundle bundle;

    LogServiceProxy(LogServiceImpl logService, Bundle bundle) {
        assert logService != null;

        this.logService = logService;
        this.bundle = bundle;
    }

    @Override
    public void log(int level, String message) {
        logService.log(bundle, null, level, message, null);
    }

    @Override
    public void log(int level, String message, Throwable exception) {
        logService.log(bundle, null, level, message, exception);
    }

    @Override
    public void log(ServiceReference sr, int level, String message) {
        logService.log(bundle, sr, level, message, null);
    }

    @Override
    public void log(ServiceReference sr, int level, String message, Throwable exception) {
        logService.log(bundle, sr, level, message, exception);
    }
}
