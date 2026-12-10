// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log.util;

import org.osgi.service.log.LogListener;


/**
 * @version $Revision: $ $Date: $
 */
public final class LogListenerHolder
{
    private final LogListener listener;
    private final SerialExecutor executor;

    public LogListenerHolder(LogListener listener)
    {
        this(listener, null);
    }

    public LogListenerHolder(LogListener listener, SerialExecutor executor)
    {
        assert listener != null;
        assert executor != null;

        this.listener = listener;
        this.executor = executor;
    }

    public SerialExecutor getExecutor()
    {
        return executor;
    }

    public LogListener getListener()
    {
        return listener;
    }

    @Override
    public boolean equals(Object o)
    {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        LogListenerHolder that = (LogListenerHolder) o;

        return listener.equals(that.listener);
    }

    @Override
    public int hashCode()
    {
        return listener.hashCode();
    }
}
