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
package org.apache.camel.dsl.jbang.core.commands.infra;

import java.util.List;
import java.util.stream.Collectors;

import org.apache.camel.dsl.jbang.core.commands.CamelCommandBaseTestSupport;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.commands.UsesFixedPort;
import org.apache.camel.dsl.jbang.core.model.InfraBaseDTO;
import org.apache.camel.util.json.Jsoner;
import org.assertj.core.api.Assertions;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;

public class InfraTest extends CamelCommandBaseTestSupport {

    /**
     * This test asserts that the reflection in InfraRun works as expected. In case of issues in the reflection, most
     * probably the affected module is camel-test-infra-common
     */
    @UsesFixedPort
    @Test
    public void runService() {
        // infraRun.doCall() is blocking, run on a new thread.
        Thread thread = new Thread(() -> {
            InfraRun infraRun = new CamelJBangMain().withPrinter(printer).command(new InfraRun());
            infraRun.setServiceName(List.of("ftp"));
            try {
                infraRun.doCall();
            } catch (Exception e) {
                printer.printErr(e);
                throw new RuntimeException(e);
            }
        });
        thread.start();

        Awaitility.await().untilAsserted(() -> {
            List<String> lines = printer.getLines();
            Assertions.assertThat(lines).anyMatch(l -> l.startsWith("Starting service ftp"))
                    // because we run headless unit test then you would see this message instead of press ENTER to stop
                    .contains("Running (use camel infra stop ftp to stop the execution)");
        });

        thread.interrupt();
    }

    @Test
    public void listServices() throws Exception {
        InfraList infraList = new CamelJBangMain().withPrinter(printer).command(new InfraList());

        infraList.doCall();

        List<String> lines = printer.getLines();
        String output = lines.stream().collect(Collectors.joining(" "));
        Assertions.assertThat(output).contains("ALIAS")
                .contains("artemis")
                .contains("amqp")
                .contains("minio");
    }

    @Test
    public void serviceDataInJsonIsNestedNotEscaped() {
        String rawServiceData = "{\"host\":\"localhost\",\"port\":61616}";
        Object serviceData = InfraBaseCommand.parseServiceData(rawServiceData);

        InfraBaseDTO dto = new InfraBaseDTO("artemis", "amqp", "AMQP broker", serviceData, true);
        String json = Jsoner.serialize(List.of(dto.toMap()));

        // serviceData is embedded as a nested JSON object (so --json is machine-parseable), not a string-escaped blob
        Assertions.assertThat(json).contains("\"serviceData\":{")
                .contains("\"host\":\"localhost\"")
                .doesNotContain("\\\"host\\\"");
    }

    @Test
    public void malformedServiceDataIsOmittedFromJson() {
        Object serviceData = InfraBaseCommand.parseServiceData("{not valid json");

        // unparseable content is dropped rather than emitted as an escaped string
        Assertions.assertThat(serviceData).isNull();

        InfraBaseDTO dto = new InfraBaseDTO("artemis", "amqp", "AMQP broker", serviceData, true);
        String json = Jsoner.serialize(List.of(dto.toMap()));

        Assertions.assertThat(json).contains("\"alias\":\"artemis\"")
                .doesNotContain("serviceData");
    }

    @Test
    public void stopHintIsOneArgument() {
        Assertions.assertThat(InfraRun.stopArgument("ftp", null, "123")).isEqualTo("ftp");
        // camel infra stop azure service-bus is not valid, and the name alone stops all azure services
        Assertions.assertThat(InfraRun.stopArgument("azure", "service-bus", "123")).isEqualTo("123");
    }
}
