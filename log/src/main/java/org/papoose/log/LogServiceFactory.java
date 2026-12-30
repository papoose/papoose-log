// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import org.osgi.framework.Bundle;
import org.osgi.framework.ServiceFactory;
import org.osgi.framework.ServiceRegistration;

/**
 * A service factory that gives each bundle its own log service. All of these log services write to
 * the log of one {@link LogServiceImpl}.
 */
class LogServiceFactory implements ServiceFactory {
    private final LogServiceImpl logService;

    LogServiceFactory(LogServiceImpl logService) {
        assert logService != null;

        this.logService = logService;
    }

    @Override
    public Object getService(Bundle bundle, ServiceRegistration registration) {
        return new LogServiceProxy(logService, bundle);
    }

    /** Does nothing. The released log service still accepts log entries. */
    @Override
    public void ungetService(Bundle bundle, ServiceRegistration registration, Object service) {}
}
