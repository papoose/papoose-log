// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log.util;

import org.osgi.service.log.LogListener;

/**
 * A log listener and the executor that calls it. Two holders are equal if their listeners are
 * equal.
 */
public final class LogListenerHolder {
    private final LogListener listener;
    private final SerialExecutor executor;

    /**
     * Creates a holder that has no executor. Use this holder only to find an equal holder.
     *
     * @param listener the log listener
     */
    public LogListenerHolder(LogListener listener) {
        assert listener != null;

        this.listener = listener;
        this.executor = null;
    }

    /**
     * Creates a holder that has an executor.
     *
     * @param listener the log listener
     * @param executor the executor that calls the listener. It must not be {@code null}.
     */
    public LogListenerHolder(LogListener listener, SerialExecutor executor) {
        assert listener != null;
        assert executor != null;

        this.listener = listener;
        this.executor = executor;
    }

    /**
     * Returns the executor that calls the listener.
     *
     * @return the executor, or {@code null} if this holder has no executor
     */
    public SerialExecutor getExecutor() {
        return executor;
    }

    /**
     * Returns the log listener.
     *
     * @return the log listener
     */
    public LogListener getListener() {
        return listener;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }

        LogListenerHolder that = (LogListenerHolder) o;

        return listener.equals(that.listener);
    }

    @Override
    public int hashCode() {
        return listener.hashCode();
    }
}
