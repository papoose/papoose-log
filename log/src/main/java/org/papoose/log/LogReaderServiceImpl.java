// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import org.osgi.framework.Bundle;
import org.osgi.framework.ServiceFactory;
import org.osgi.framework.ServiceRegistration;

/**
 */
public class LogReaderServiceImpl implements ServiceFactory
{
    private final LogServiceImpl logService;

    public LogReaderServiceImpl(LogServiceImpl logService)
    {
        if (logService == null) throw new IllegalArgumentException("LogService cannot be null");
        this.logService = logService;
    }

    public Object getService(Bundle bundle, ServiceRegistration registration)
    {
        Object service = new LogReaderServiceProxy(logService);

        return service;
    }

    public void ungetService(Bundle bundle, ServiceRegistration registration, Object service)
    {
        ((LogReaderServiceProxy) service).unregister();
    }

}
