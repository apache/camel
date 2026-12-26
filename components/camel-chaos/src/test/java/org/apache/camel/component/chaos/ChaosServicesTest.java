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
package org.apache.camel.component.chaos;

import java.nio.file.Path;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-26806: the container of a camel infra service, from the file camel infra run writes per service in the Camel
 * directory, while its process is alive.
 */
class ChaosServicesTest {

    @TempDir
    Path camelDir;

    @Test
    void theContainerOfAServiceThatRuns() throws Exception {
        FakeServices services = FakeServices.kafka(camelDir);

        ChaosServices.Container kafka = services.find("kafka");
        assertThat(kafka).isEqualTo(new ChaosServices.Container("kafka", 4242, "abc123def456"));
        assertThat(services.whyNot("kafka")).isNull();
        assertThat(services.state(kafka)).isEqualTo(ChaosServices.RUNNING);
    }

    @Test
    void aServiceWhoseProcessEndedOrAnotherServiceIsNotIt() throws Exception {
        FakeServices services = new FakeServices(camelDir, pid -> Set.of(7L, 8L).contains(pid));
        // the process of camel infra ended, and kafka-ui is another service
        services.write("infra-kafka-6.json", "{\"containerId\": \"dead00000000\"}");
        services.write("infra-kafka-ui-7.json", "{\"containerId\": \"ui0000000000\"}");
        services.write("infra-nats-8.json", "{\"containerId\": \"nats00000000\"}");

        assertThat(services.find("kafka")).isNull();
        assertThat(services.whyNot("kafka")).isEqualTo(
                "camel infra runs no service kafka (start it with camel infra run kafka)");
        assertThat(services.find("kafka-ui").id()).isEqualTo("ui0000000000");
    }

    @Test
    void theNewestOfTwoAndTheNameWhenThereIsNoId() throws Exception {
        FakeServices services = new FakeServices(camelDir, pid -> true);
        services.write("infra-postgres-100.json", "{\"containerId\": \"old000000000\"}");
        services.write("infra-postgres-200.json", "{\"containerName\": \"camel-postgres\"}");

        assertThat(services.find("postgres").id()).isEqualTo("camel-postgres");
    }

    @Test
    void aContainerIdThatDockerCouldTakeForAnOptionIsNotUsed() throws Exception {
        FakeServices services = new FakeServices(camelDir, pid -> true);
        services.write("infra-mq-1.json", "{\"containerId\": \"--help\"}");

        assertThat(services.find("mq")).isNull();
        assertThat(services.whyNot("mq"))
                .isEqualTo("the service mq of camel infra runs in no container, so chaos cannot pause or stop it");
    }

    @Test
    void aContainerThatIsGone() throws Exception {
        FakeServices services = FakeServices.kafka(camelDir);
        services.states.clear();

        assertThat(services.state(services.find("kafka"))).isEqualTo(ChaosServices.GONE);
    }
}
