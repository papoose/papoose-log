// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.tck.log;

import static org.ops4j.pax.exam.CoreOptions.mavenBundle;
import static org.ops4j.pax.exam.CoreOptions.options;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.ops4j.pax.exam.Configuration;
import org.ops4j.pax.exam.Option;
import org.ops4j.pax.exam.junit.PaxExam;

/** */
@RunWith(PaxExam.class)
public class FelixLogServiceImplTest extends BaseLogServiceImplTest {
    @Configuration
    public Option[] configure() {
        return options(
                baseOptions(),
                mavenBundle()
                        .groupId("org.apache.felix")
                        .artifactId("org.apache.felix.log")
                        .versionAsInProject());
    }

    @Test
    public void test() throws Exception {
        // https://issues.apache.org/jira/browse/FELIX-2406
    }
}
