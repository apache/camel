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
package org.apache.camel.main;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.StartupStepRecorder;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The startup recorder values off and jfr are aliases of false and java-flight-recorder, also for runtimes (such as
 * Spring Boot) that call {@link DefaultConfigurationConfigurer} directly, without the early mapping of Camel Main.
 */
class DefaultConfigurationConfigurerStartupRecorderTest {

    @Test
    void offDisablesTheRecorder() throws Exception {
        assertRecorderDisabled("off");
    }

    @Test
    void falseDisablesTheRecorder() throws Exception {
        assertRecorderDisabled("false");
    }

    @Test
    void jfrRequiresCamelJfr() throws Exception {
        assertRequiresCamelJfr("jfr");
    }

    @Test
    void javaFlightRecorderRequiresCamelJfr() throws Exception {
        assertRequiresCamelJfr("java-flight-recorder");
    }

    private static void assertRecorderDisabled(String value) throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            StartupStepRecorder recorder = context.getCamelContextExtension().getStartupStepRecorder();
            recorder.setEnabled(true);

            MainConfigurationProperties config = new MainConfigurationProperties();
            config.setStartupRecorder(value);
            DefaultConfigurationConfigurer.configure(context, config);

            assertThat(context.getCamelContextExtension().getStartupStepRecorder().isEnabled()).isFalse();
        }
    }

    private static void assertRequiresCamelJfr(String value) throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            MainConfigurationProperties config = new MainConfigurationProperties();
            config.setStartupRecorder(value);

            // camel-jfr is not on the classpath of this module
            assertThatThrownBy(() -> DefaultConfigurationConfigurer.configure(context, config))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("camel-jfr");
        }
    }
}
