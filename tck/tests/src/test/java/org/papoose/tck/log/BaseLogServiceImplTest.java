// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.tck.log;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.ops4j.pax.exam.CoreOptions.composite;
import static org.ops4j.pax.exam.CoreOptions.junitBundles;
import static org.ops4j.pax.exam.CoreOptions.mavenBundle;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.ops4j.pax.exam.Option;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;
import org.osgi.service.log.LogEntry;
import org.osgi.service.log.LogListener;
import org.osgi.service.log.LogReaderService;
import org.osgi.service.log.LogService;
import org.papoose.test.bundles.share.Share;
import org.papoose.test.bundles.share.ShareListener;

import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.inject.Inject;

/** */
public abstract class BaseLogServiceImplTest {
    @Inject protected BundleContext bundleContext;
    protected ServiceReference<Share> shareReference;
    protected Share share;

    /**
     * Bundles every implementation test needs: the OSGi compendium API, the shared state bundle and
     * the test bundle, which is installed but not started.
     */
    protected static Option baseOptions() {
        return composite(
                junitBundles(),
                mavenBundle()
                        .groupId("org.osgi")
                        .artifactId("org.osgi.compendium")
                        .versionAsInProject(),
                mavenBundle()
                        .groupId("org.papoose.test.bundles")
                        .artifactId("test-share")
                        .versionAsInProject(),
                mavenBundle()
                        .groupId("org.papoose.cmpn.tck.bundles")
                        .artifactId("bundle")
                        .versionAsInProject()
                        .noStart());
    }

    @Test
    public void test() throws Exception {
        assertNotNull(bundleContext);

        ServiceReference<LogService> sr = bundleContext.getServiceReference(LogService.class);
        LogService logService = bundleContext.getService(sr);
        assertNotNull(logService);

        ServiceReference<LogReaderService> lrsr =
                bundleContext.getServiceReference(LogReaderService.class);
        LogReaderService logReaderService = bundleContext.getService(lrsr);
        assertNotNull(logReaderService);

        final int NUM_LISTENERS = 100;
        final int NUM_MESSAGES = 1000;
        final AtomicReference<CountDownLatch> latch = new AtomicReference<>();
        final AtomicInteger count = new AtomicInteger();
        final AtomicBoolean error = new AtomicBoolean(false);
        LogListener listener;
        logReaderService.addLogListener(
                listener =
                        new LogListener() {
                            int counter = 0;

                            public void logged(LogEntry entry) {
                                if (entry.getMessage().startsWith("Test")) {
                                    error.set(
                                            error.get()
                                                    || !("Test" + (counter++))
                                                            .equals(entry.getMessage()));

                                    count.incrementAndGet();
                                    latch.get().countDown();
                                }
                            }
                        });

        for (int i = 1; i < NUM_LISTENERS; i++) {
            logReaderService.addLogListener(
                    new LogListener() {
                        int counter = 0;

                        public void logged(LogEntry entry) {
                            if (entry.getMessage().startsWith("Test")) {
                                error.set(
                                        error.get()
                                                || !("Test" + (counter++))
                                                        .equals(entry.getMessage()));
                                latch.get().countDown();
                            }
                        }
                    });
        }

        latch.set(new CountDownLatch(NUM_LISTENERS * NUM_MESSAGES));
        for (int i = 0; i < NUM_MESSAGES; i++) {
            logService.log(LogService.LOG_INFO, "Test" + i);
        }

        Enumeration<?> enumeration = logReaderService.getLog();
        for (int i = 0; i < 100; i++) {
            LogEntry logEntry = (LogEntry) enumeration.nextElement();
            assertEquals("Test" + (999 - i), logEntry.getMessage());
        }

        assertFalse(enumeration.hasMoreElements());

        latch.get().await();

        assertEquals(NUM_MESSAGES, count.get());
        assertFalse(error.get());

        logReaderService.removeLogListener(listener);

        latch.set(new CountDownLatch((NUM_LISTENERS - 1) * NUM_MESSAGES));
        for (int i = 0; i < NUM_MESSAGES; i++) {
            logService.log(LogService.LOG_INFO, "Test" + i);
        }

        latch.get().await();

        assertEquals(NUM_MESSAGES, count.get());
    }

    @Test
    public void testBundleUnregsiter() throws Exception {
        final Map<String, Object> state = new HashMap<>();
        share.addListener(
                new ShareListener() {
                    public void get(String key, Object value) {}

                    public void put(String key, Object value) {
                        state.put(key, value);
                    }

                    public void clear() {}
                });
        Bundle test = null;
        for (Bundle b : bundleContext.getBundles()) {
            if ("org.papoose.cmpn.tck.bundle".equals(b.getSymbolicName())) {
                test = b;
                break;
            }
        }

        assertNotNull(test);

        test.start();

        ServiceReference<LogService> sr = bundleContext.getServiceReference(LogService.class);
        LogService logService = bundleContext.getService(sr);
        assertNotNull(logService);

        logService.log(LogService.LOG_INFO, "TEST");

        Thread.sleep(100);

        LogEntry logEntry = (LogEntry) state.get("LOG");
        assertNotNull(logEntry);
        assertEquals("TEST", logEntry.getMessage());

        state.clear();
        test.stop();
        test.uninstall();

        logService.log(LogService.LOG_INFO, "STOPPED");

        assertEquals(null, state.get("STOPPED"));
    }

    @Before
    public void baseBefore() {
        shareReference = bundleContext.getServiceReference(Share.class);
        share = bundleContext.getService(shareReference);
    }

    @After
    public void baseAfter() {
        bundleContext.ungetService(shareReference);
        shareReference = null;
        share = null;
    }
}
