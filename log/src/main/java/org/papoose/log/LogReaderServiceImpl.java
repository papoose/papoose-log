// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import org.osgi.framework.Bundle;
import org.osgi.framework.ServiceFactory;
import org.osgi.framework.ServiceRegistration;

/**
 * A service factory that gives each bundle a log reader service for one {@link LogServiceImpl}.
 * When a bundle releases its service, the factory removes the log listeners of that bundle.
 */
public class LogReaderServiceImpl implements ServiceFactory {
    private final LogServiceImpl logService;

    /**
     * Creates a factory.
     *
     * @param logService the log service that the log reader services read
     * @throws IllegalArgumentException if {@code logService} is {@code null}
     */
    public LogReaderServiceImpl(LogServiceImpl logService) {
        if (logService == null) {
            throw new IllegalArgumentException("LogService cannot be null");
        }
        this.logService = logService;
    }

    @Override
    public Object getService(Bundle bundle, ServiceRegistration registration) {
        Object service = new LogReaderServiceProxy(logService);

        return service;
    }

    @Override
    public void ungetService(Bundle bundle, ServiceRegistration registration, Object service) {
        ((LogReaderServiceProxy) service).unregister();
    }
}
