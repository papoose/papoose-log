// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log;

import org.osgi.service.log.LogEntry;
import org.osgi.service.log.LogListener;
import org.osgi.service.log.LogReaderService;

import java.util.Enumeration;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * The log reader service that one bundle uses. The proxy records the log listeners that the bundle
 * adds. {@link #unregister()} removes all of these listeners.
 */
class LogReaderServiceProxy implements LogReaderService {
    private final LogServiceImpl logService;
    private final Set<LogListener> listeners = new CopyOnWriteArraySet<>();

    LogReaderServiceProxy(LogServiceImpl logService) {
        assert logService != null;

        this.logService = logService;
    }

    public void addLogListener(LogListener listener) {
        logService.addLogListener(listener);
        listeners.add(listener);
    }

    public void removeLogListener(LogListener listener) {
        logService.removeLogListener(listener);
        listeners.remove(listener);
    }

    public Enumeration<LogEntry> getLog() {
        Enumeration<LogEntry> enumeration = logService.getLog();

        return enumeration;
    }

    void unregister() {
        for (LogListener listener : listeners) {
            logService.removeLogListener(listener);
        }
        listeners.clear();
    }
}
