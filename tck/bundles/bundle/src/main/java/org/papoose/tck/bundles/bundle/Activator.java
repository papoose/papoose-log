// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.tck.bundles.bundle;

import org.osgi.framework.BundleActivator;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;
import org.osgi.service.log.LogEntry;
import org.osgi.service.log.LogListener;
import org.osgi.service.log.LogReaderService;
import org.papoose.test.bundles.share.Share;

/**
 * The activator of a test bundle. On start, it adds a log listener to the log reader service. The
 * listener puts each log entry with the message {@code TEST} into the {@link Share} service with
 * the key {@code LOG}.
 */
public class Activator implements BundleActivator {
    @Override
    public void start(final BundleContext context) throws Exception {
        ServiceReference shareReference = context.getServiceReference(Share.class.getName());
        final Share share = (Share) context.getService(shareReference);

        ServiceReference logReference =
                context.getServiceReference(LogReaderService.class.getName());
        LogReaderService logReader = (LogReaderService) context.getService(logReference);

        logReader.addLogListener(
                new LogListener() {
                    public void logged(LogEntry entry) {
                        if ("TEST".equals(entry.getMessage())) {
                            share.put("LOG", entry);
                        }
                    }
                });
    }

    @Override
    public void stop(BundleContext context) throws Exception {
        // normally one would be symmetric and unregister service but,
        // we are testing the service's ability to catch this
    }
}
