// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.tck.log;

import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.After;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.ops4j.pax.exam.CoreOptions.mavenBundle;
import static org.ops4j.pax.exam.CoreOptions.options;
import org.ops4j.pax.exam.Configuration;
import org.ops4j.pax.exam.Option;
import org.ops4j.pax.exam.junit.PaxExam;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;
import org.osgi.service.log.LogEntry;
import org.osgi.service.log.LogListener;
import org.osgi.service.log.LogReaderService;
import org.osgi.service.log.LogService;

import org.papoose.log.LogReaderServiceImpl;
import org.papoose.log.LogServiceImpl;
import org.papoose.test.bundles.share.Share;
import org.papoose.test.bundles.share.ShareListener;


/**
 * @version $Revision: $ $Date: $
 */
@RunWith(PaxExam.class)
public class EquinoxLogServiceImplTest extends BaseLogServiceImplTest
{

    @Configuration
    public Option[] configure()
    {
        return options(
                baseOptions(),
                mavenBundle().groupId("org.eclipse.platform").artifactId("org.eclipse.equinox.supplement").versionAsInProject(),
                mavenBundle().groupId("org.eclipse.equinox").artifactId("log").versionAsInProject()
        );
    }
}