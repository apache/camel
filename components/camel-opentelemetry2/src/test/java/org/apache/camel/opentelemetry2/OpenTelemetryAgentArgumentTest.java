/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.opentelemetry2;

import org.junit.jupiter.api.Test;

import static org.apache.camel.opentelemetry2.OpenTelemetryTracer.isOpenTelemetryAgentArgument;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-29013: the OpenTelemetry Java agent is recognized by the file name of its jar, not by the directory or the
 * options of another agent.
 */
class OpenTelemetryAgentArgumentTest {

    @Test
    void theOpenTelemetryAgent() {
        assertTrue(isOpenTelemetryAgentArgument("-javaagent:opentelemetry-javaagent.jar"));
        assertTrue(isOpenTelemetryAgentArgument("-javaagent:/opt/otel/opentelemetry-javaagent-2.10.0.jar"));
        assertTrue(isOpenTelemetryAgentArgument("-javaagent:C:\\otel\\OpenTelemetry-JavaAgent.jar"));
        assertTrue(isOpenTelemetryAgentArgument("-javaagent:/opt/opentelemetry-javaagent.jar=some.option=a"));
    }

    @Test
    void anotherAgent() {
        // JaCoCo of the coverage build, writing to the target directory of this module
        assertFalse(isOpenTelemetryAgentArgument(
                "-javaagent:/home/jenkins/.m2/repository/org/jacoco/org.jacoco.agent/0.8.15/org.jacoco.agent-0.8.15-runtime.jar"
                                                 + "=destfile=/home/jenkins/camel/components/camel-opentelemetry2/target/jacoco.exec"));
        assertFalse(isOpenTelemetryAgentArgument("-javaagent:/work/opentelemetry-demo/byte-buddy-agent.jar"));
        assertFalse(isOpenTelemetryAgentArgument("-javaagent:C:\\opentelemetry\\agent.jar"));
    }

    @Test
    void notAnAgent() {
        assertFalse(isOpenTelemetryAgentArgument("-Dotel.javaagent.enabled=true"));
        assertFalse(isOpenTelemetryAgentArgument("-Xmx1g"));
    }
}
