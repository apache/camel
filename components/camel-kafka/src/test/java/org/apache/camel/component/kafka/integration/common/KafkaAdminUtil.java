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

package org.apache.camel.component.kafka.integration.common;

import java.util.Collections;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.camel.test.infra.kafka.services.ContainerLocalAuthKafkaService;
import org.apache.camel.test.infra.kafka.services.KafkaService;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.ConsumerGroupDescription;
import org.apache.kafka.clients.admin.KafkaAdminClient;
import org.apache.kafka.common.config.SaslConfigs;
import org.apache.kafka.common.errors.GroupIdNotFoundException;
import org.apache.kafka.common.errors.UnknownTopicOrPartitionException;
import org.junit.jupiter.api.Assertions;

public final class KafkaAdminUtil {

    private KafkaAdminUtil() {

    }

    public static AdminClient createAdminClient(KafkaService service) {
        final Properties properties = new Properties();
        properties.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, service.getBootstrapServers());

        return KafkaAdminClient.create(properties);
    }

    public static Map<String, ConsumerGroupDescription> getConsumerGroupInfo(String groupId, AdminClient kafkaAdminClient)
            throws InterruptedException, ExecutionException, TimeoutException {
        return kafkaAdminClient.describeConsumerGroups(Collections.singletonList(groupId)).all().get(30, TimeUnit.SECONDS);
    }

    public static void assertGroupIsConnected(String groupId, AdminClient kafkaAdminClient) {
        final Map<String, ConsumerGroupDescription> allGroups
                = Assertions.assertDoesNotThrow(() -> getConsumerGroupInfo(groupId, kafkaAdminClient));

        Assertions.assertTrue(allGroups.size() >= 1, "There should be at least one group named" + groupId);

        final ConsumerGroupDescription groupInfo = allGroups.get("KafkaConsumerAuthIT");
        Assertions.assertNotNull(groupInfo, "There should be at least one group named KafkaConsumerAuthIT");
    }

    /**
     * Asserts that no consumer ever joined the given consumer group. A Kafka 4 broker answers GROUP_ID_NOT_FOUND when
     * describing a consumer group that does not exist, instead of describing a dead group without members.
     */
    public static void assertGroupDoesNotExist(String groupId, AdminClient kafkaAdminClient) {
        ExecutionException e = Assertions.assertThrows(ExecutionException.class,
                () -> getConsumerGroupInfo(groupId, kafkaAdminClient));
        Assertions.assertInstanceOf(GroupIdNotFoundException.class, e.getCause(),
                "The consumer group " + groupId + " should not exist");
    }

    /**
     * Deletes the topic and waits for the deletion. A topic that does not exist (for example because the test never
     * produced to it) is ignored.
     */
    public static void deleteTopic(String topic, AdminClient kafkaAdminClient)
            throws InterruptedException, ExecutionException, TimeoutException {
        try {
            kafkaAdminClient.deleteTopics(Collections.singletonList(topic)).all().get(30, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            if (!(e.getCause() instanceof UnknownTopicOrPartitionException)) {
                throw e;
            }
        }
    }

    public static AdminClient createAuthAdminClient(KafkaService service) {
        final Properties properties = new Properties();
        properties.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, service.getBootstrapServers());
        properties.put(AdminClientConfig.SECURITY_PROTOCOL_CONFIG, "SASL_PLAINTEXT");
        properties.put(SaslConfigs.SASL_MECHANISM, "PLAIN");
        properties.put(SaslConfigs.SASL_JAAS_CONFIG,
                ContainerLocalAuthKafkaService.generateSimpleSaslJaasConfig("admin", "admin-secret"));

        return AdminClient.create(properties);
    }
}
