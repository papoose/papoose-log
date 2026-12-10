// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import java.util.Enumeration;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.logging.Logger;

import org.osgi.service.log.LogEntry;
import org.osgi.service.log.LogListener;
import org.osgi.service.log.LogReaderService;


/**
 * @version $Revision: $ $Date: $
 */
class LogReaderServiceProxy implements LogReaderService
{
    private final static String CLASS_NAME = LogReaderServiceProxy.class.getName();
    private final static Logger LOGGER = Logger.getLogger(CLASS_NAME);
    private final LogServiceImpl logService;
    private final Set<LogListener> listeners = new CopyOnWriteArraySet<LogListener>();

    LogReaderServiceProxy(LogServiceImpl logService)
    {
        assert logService != null;

        this.logService = logService;
    }

    public void addLogListener(LogListener listener)
    {
        LOGGER.entering(CLASS_NAME, "addLogListener", listener);

        logService.addLogListener(listener);
        listeners.add(listener);

        LOGGER.exiting(CLASS_NAME, "addLogListener");
    }

    public void removeLogListener(LogListener listener)
    {
        LOGGER.entering(CLASS_NAME, "removeLogListener", listener);

        logService.removeLogListener(listener);
        listeners.remove(listener);

        LOGGER.exiting(CLASS_NAME, "removeLogListener");
    }

    public Enumeration<LogEntry> getLog()
    {
        LOGGER.entering(CLASS_NAME, "getLog");

        Enumeration<LogEntry> enumeration = logService.getLog();

        LOGGER.exiting(CLASS_NAME, "getLog", enumeration);

        return enumeration;
    }

    void unregister()
    {
        LOGGER.entering(CLASS_NAME, "unregister");

        for (LogListener listener : listeners) logService.removeLogListener(listener);
        listeners.clear();

        LOGGER.exiting(CLASS_NAME, "unregister");
    }
}
