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
package org.apache.camel.test.infra.kafka.services;

import org.apache.camel.test.infra.common.services.ContainerService;
import org.apache.camel.test.infra.kafka.common.KafkaProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

// Credentials are intentional test-only fixtures for testcontainer services — no security risk
@SuppressWarnings("java:S2068")
public class ContainerLocalAuthKafkaService implements KafkaService, ContainerService<KafkaContainer> {
    private static final Logger LOG = LoggerFactory.getLogger(ContainerLocalAuthKafkaService.class);
    protected final KafkaContainer kafka;

    public static class TransientAuthenticatedKafkaContainer extends KafkaContainer {
        public TransientAuthenticatedKafkaContainer(String jaasConfigFile) {
            super(DockerImageName.parse(System.getProperty(
                    KafkaProperties.KAFKA_CONTAINER,
                    KafkaServiceFactory.ContainerLocalKafkaService.KAFKA_IMAGE_NAME))
                    .asCompatibleSubstituteFor("apache/kafka"));

            final MountableFile mountableFile = MountableFile.forClasspathResource(jaasConfigFile);
            LOG.debug("Using mountable file at: {}", mountableFile.getFilesystemPath());
            withCopyFileToContainer(mountableFile, "/tmp/kafka-jaas.config")
                    .withEnv("KAFKA_OPTS", "-Djava.security.auth.login.config=/tmp/kafka-jaas.config")
                    // keep the listeners of KafkaContainer (PLAINTEXT on the mapped port 9092, BROKER and CONTROLLER),
                    // only the PLAINTEXT listener that the clients connect to requires SASL
                    .withEnv("KAFKA_LISTENER_SECURITY_PROTOCOL_MAP",
                            "BROKER:PLAINTEXT,PLAINTEXT:SASL_PLAINTEXT,CONTROLLER:PLAINTEXT")
                    .withEnv("KAFKA_SASL_MECHANISM_INTER_BROKER_PROTOCOL", "PLAIN")
                    .withEnv("KAFKA_SASL_ENABLED_MECHANISMS", "PLAIN");
        }
    }

    /**
     * A container whose client listener is bound to the given host port, so that a new container can be reached at the
     * address of a previous one. The caller chooses a free port (for example with {@code AvailablePortFinder.find()} of
     * camel-test-junit6) and passes the same port to each container.
     */
    public static class StaticKafkaContainer extends TransientAuthenticatedKafkaContainer {
        private static final int KAFKA_PORT = 9092;

        public StaticKafkaContainer(String jaasConfigFile, int hostPort) {
            super(jaasConfigFile);

            // KafkaContainer already exposes the client listener port, only fix its host port
            addFixedExposedPort(hostPort, KAFKA_PORT);
        }
    }

    public ContainerLocalAuthKafkaService(String jaasConfigFile) {
        kafka = initContainer(jaasConfigFile);
    }

    public ContainerLocalAuthKafkaService(KafkaContainer kafka) {
        this.kafka = kafka;
    }

    protected KafkaContainer initContainer(String jaasConfigFile) {
        return new TransientAuthenticatedKafkaContainer(jaasConfigFile);
    }

    public String getBootstrapServers() {
        return kafka.getBootstrapServers();
    }

    @Override
    public String brokers() {
        return getBootstrapServers();
    }

    @Override
    public void registerProperties() {
        System.setProperty(KafkaProperties.KAFKA_BOOTSTRAP_SERVERS, getBootstrapServers());
    }

    @Override
    public void initialize() {
        kafka.start();
        registerProperties();

        LOG.info("Kafka bootstrap server running at address {}", kafka.getBootstrapServers());
    }

    @Override
    public void shutdown() {
        kafka.stop();
    }

    @Override
    public KafkaContainer getContainer() {
        return kafka;
    }

    /**
     * This method can be used by tests to get a sample 'sasl.jaas.config' configuration for the given user and password
     *
     * @param  username the user to create the config for
     * @param  password the password for the user
     * @return          A string with the configuration
     */
    public static String generateSimpleSaslJaasConfig(String username, String password) {
        return String.format("org.apache.kafka.common.security.plain.PlainLoginModule required username='%s' password='%s';",
                username, password);
    }
}
