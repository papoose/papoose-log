// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.tck.log;

import static org.ops4j.pax.exam.CoreOptions.mavenBundle;
import static org.ops4j.pax.exam.CoreOptions.options;

import org.junit.After;
import org.junit.Before;
import org.junit.runner.RunWith;
import org.ops4j.pax.exam.Configuration;
import org.ops4j.pax.exam.Option;
import org.ops4j.pax.exam.junit.PaxExam;
import org.osgi.framework.ServiceRegistration;
import org.osgi.service.log.LogReaderService;
import org.osgi.service.log.LogService;
import org.papoose.log.LogReaderServiceImpl;
import org.papoose.log.LogServiceImpl;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** */
@RunWith(PaxExam.class)
public class PapooseLogServiceImplTest extends BaseLogServiceImplTest {
    private ExecutorService executor;
    private LogServiceImpl logServiceImpl;
    private ServiceRegistration<?> logServiceReference;
    private ServiceRegistration<?> logReaderServiceReference;

    @Configuration
    public Option[] configure() {
        return options(
                baseOptions(),
                mavenBundle()
                        .groupId("org.papoose.cmpn")
                        .artifactId("papoose-log")
                        .versionAsInProject());
    }

    @Before
    public void before() {
        executor =
                new ThreadPoolExecutor(
                        1, 5, 100, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());

        logServiceImpl = new LogServiceImpl(bundleContext, executor);
        logServiceImpl.setLimit(100);

        logServiceImpl.start();

        logServiceReference =
                bundleContext.registerService(LogService.class.getName(), logServiceImpl, null);
        logReaderServiceReference =
                bundleContext.registerService(
                        LogReaderService.class.getName(),
                        new LogReaderServiceImpl(logServiceImpl),
                        null);
    }

    @After
    public void after() {
        logReaderServiceReference.unregister();
        logServiceReference.unregister();

        logServiceImpl.stop();
        executor.shutdown();
    }
}
