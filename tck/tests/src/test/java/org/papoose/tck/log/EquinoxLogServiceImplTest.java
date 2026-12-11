// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.tck.log;

import static org.ops4j.pax.exam.CoreOptions.mavenBundle;
import static org.ops4j.pax.exam.CoreOptions.options;

import org.junit.runner.RunWith;
import org.ops4j.pax.exam.Configuration;
import org.ops4j.pax.exam.Option;
import org.ops4j.pax.exam.junit.PaxExam;

/** */
@RunWith(PaxExam.class)
public class EquinoxLogServiceImplTest extends BaseLogServiceImplTest {

    @Configuration
    public Option[] configure() {
        return options(
                baseOptions(),
                mavenBundle()
                        .groupId("org.eclipse.platform")
                        .artifactId("org.eclipse.equinox.supplement")
                        .versionAsInProject(),
                mavenBundle()
                        .groupId("org.eclipse.equinox")
                        .artifactId("log")
                        .versionAsInProject());
    }
}
