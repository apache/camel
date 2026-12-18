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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.apache.camel.test.infra.common.services.ContainerService;
import org.apache.camel.test.infra.kafka.common.KafkaProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * A Kafka container whose external listener uses TLS: either the SSL security protocol, with client authentication
 * required (mutual TLS), or the SASL_SSL security protocol, with SASL/PLAIN over TLS.
 * <p>
 * The key stores and trust stores are generated with the {@code keytool} of the running JDK when the service starts, in
 * a temporary directory that is removed when the service stops: no certificate is kept in the source tree. The
 * certificate of the broker is self-signed and valid for {@code localhost}, {@code 127.0.0.1} and the host of the
 * container, so the clients keep the default host name verification.
 * <p>
 * The listener between the brokers and the controller listener stay in plain text, only the listener that the tests
 * connect to is secured. It keeps the name {@code PLAINTEXT}, which {@link KafkaContainer} uses for the advertised
 * listener of the mapped port, but its security protocol is SSL or SASL_SSL.
 */
// Passwords are intentional test-only fixtures for testcontainer services — no security risk
@SuppressWarnings("java:S2068")
public class ContainerLocalSslKafkaService implements KafkaService, ContainerService<KafkaContainer> {

    /**
     * The password of all the generated key stores and trust stores, and of their keys
     */
    public static final String STORE_PASSWORD = "camel-store-secret";

    /**
     * The type of all the generated key stores and trust stores
     */
    public static final String STORE_TYPE = "PKCS12";

    private static final Logger LOG = LoggerFactory.getLogger(ContainerLocalSslKafkaService.class);

    private static final String CONTAINER_STORE_DIR = "/tmp/";
    private static final String BROKER_KEYSTORE = "kafka.broker.keystore.p12";
    private static final String BROKER_TRUSTSTORE = "kafka.broker.truststore.p12";
    private static final String CLIENT_KEYSTORE = "kafka.client.keystore.p12";
    private static final String CLIENT_TRUSTSTORE = "kafka.client.truststore.p12";
    private static final String CONTAINER_JAAS_CONFIG = "/tmp/kafka-jaas.config";

    private final KafkaContainer kafka;
    private final String securityProtocol;
    private final boolean clientAuthentication;
    private Path storeDirectory;

    protected ContainerLocalSslKafkaService(String securityProtocol, String jaasConfigFile) {
        this.securityProtocol = securityProtocol;
        this.clientAuthentication = jaasConfigFile == null;
        this.kafka = initContainer(jaasConfigFile);
    }

    /**
     * Creates a service whose listener uses the SSL security protocol and requires the clients to authenticate with a
     * certificate (mutual TLS). The clients use {@link #getClientKeystoreLocation()} and
     * {@link #getClientTruststoreLocation()}.
     */
    public static ContainerLocalSslKafkaService ssl() {
        return new ContainerLocalSslKafkaService("SSL", null);
    }

    /**
     * Creates a service whose listener uses the SASL_SSL security protocol with the PLAIN mechanism. The clients use
     * {@link #getClientTruststoreLocation()} and the credentials of the given JAAS configuration (see
     * {@link ContainerLocalAuthKafkaService#generateSimpleSaslJaasConfig(String, String)}).
     *
     * @param jaasConfigFile the class path resource with the {@code KafkaServer} JAAS configuration of the broker
     */
    public static ContainerLocalSslKafkaService saslSsl(String jaasConfigFile) {
        return new ContainerLocalSslKafkaService("SASL_SSL", jaasConfigFile);
    }

    protected KafkaContainer initContainer(String jaasConfigFile) {
        KafkaContainer container = new KafkaContainer(
                DockerImageName.parse(System.getProperty(
                        KafkaProperties.KAFKA_CONTAINER,
                        KafkaServiceFactory.ContainerLocalKafkaService.KAFKA_IMAGE_NAME))
                        .asCompatibleSubstituteFor("apache/kafka"));

        container.withEnv("KAFKA_LISTENER_SECURITY_PROTOCOL_MAP",
                "BROKER:PLAINTEXT,PLAINTEXT:" + securityProtocol + ",CONTROLLER:PLAINTEXT")
                .withEnv("KAFKA_SSL_KEYSTORE_LOCATION", CONTAINER_STORE_DIR + BROKER_KEYSTORE)
                .withEnv("KAFKA_SSL_KEYSTORE_PASSWORD", STORE_PASSWORD)
                .withEnv("KAFKA_SSL_KEYSTORE_TYPE", STORE_TYPE)
                .withEnv("KAFKA_SSL_KEY_PASSWORD", STORE_PASSWORD);

        if (clientAuthentication) {
            container.withEnv("KAFKA_SSL_TRUSTSTORE_LOCATION", CONTAINER_STORE_DIR + BROKER_TRUSTSTORE)
                    .withEnv("KAFKA_SSL_TRUSTSTORE_PASSWORD", STORE_PASSWORD)
                    .withEnv("KAFKA_SSL_TRUSTSTORE_TYPE", STORE_TYPE)
                    .withEnv("KAFKA_SSL_CLIENT_AUTH", "required");
        } else {
            final MountableFile jaasConfig = MountableFile.forClasspathResource(jaasConfigFile);
            LOG.debug("Using mountable file at: {}", jaasConfig.getFilesystemPath());
            container.withCopyFileToContainer(jaasConfig, CONTAINER_JAAS_CONFIG)
                    .withEnv("KAFKA_OPTS", "-Djava.security.auth.login.config=" + CONTAINER_JAAS_CONFIG)
                    .withEnv("KAFKA_SASL_ENABLED_MECHANISMS", "PLAIN");
        }

        return container;
    }

    /**
     * The security protocol that the clients must use: SSL or SASL_SSL
     */
    public String getSecurityProtocol() {
        return securityProtocol;
    }

    /**
     * The location, on the local file system, of the trust store with the certificate of the broker
     */
    public String getClientTruststoreLocation() {
        return storeLocation(CLIENT_TRUSTSTORE);
    }

    /**
     * The location, on the local file system, of the key store with the certificate of the client, which the broker
     * trusts. Only for the service created with {@link #ssl()}.
     */
    public String getClientKeystoreLocation() {
        if (!clientAuthentication) {
            throw new IllegalStateException("The broker does not authenticate the clients with a certificate");
        }
        return storeLocation(CLIENT_KEYSTORE);
    }

    private String storeLocation(String name) {
        if (storeDirectory == null) {
            throw new IllegalStateException("The key stores are generated when the service is initialized");
        }
        return storeDirectory.resolve(name).toAbsolutePath().toString();
    }

    /**
     * The security properties for a plain Kafka client (producer, consumer or admin client) of this broker, without the
     * SASL credentials
     */
    public Map<String, String> getClientSecurityProperties() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put("security.protocol", securityProtocol);
        props.put("ssl.truststore.location", getClientTruststoreLocation());
        props.put("ssl.truststore.password", STORE_PASSWORD);
        props.put("ssl.truststore.type", STORE_TYPE);
        if (clientAuthentication) {
            props.put("ssl.keystore.location", getClientKeystoreLocation());
            props.put("ssl.keystore.password", STORE_PASSWORD);
            props.put("ssl.keystore.type", STORE_TYPE);
            props.put("ssl.key.password", STORE_PASSWORD);
        }
        return props;
    }

    @Override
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
        generateStores();

        kafka.withCopyFileToContainer(MountableFile.forHostPath(storeDirectory.resolve(BROKER_KEYSTORE), 0644),
                CONTAINER_STORE_DIR + BROKER_KEYSTORE);
        if (clientAuthentication) {
            kafka.withCopyFileToContainer(MountableFile.forHostPath(storeDirectory.resolve(BROKER_TRUSTSTORE), 0644),
                    CONTAINER_STORE_DIR + BROKER_TRUSTSTORE);
        }

        kafka.start();
        registerProperties();

        LOG.info("Kafka bootstrap server running at address {} with security protocol {}", kafka.getBootstrapServers(),
                securityProtocol);
    }

    @Override
    public void shutdown() {
        try {
            kafka.stop();
        } finally {
            deleteStores();
        }
    }

    @Override
    public KafkaContainer getContainer() {
        return kafka;
    }

    private void generateStores() {
        try {
            storeDirectory = Files.createTempDirectory("camel-kafka-ssl");

            // the broker certificate must match the host name that the clients connect to (host name verification)
            Set<String> hosts = new LinkedHashSet<>(List.of("localhost", "127.0.0.1", kafka.getHost()));
            List<String> subjectAlternativeNames = new ArrayList<>();
            for (String host : hosts) {
                subjectAlternativeNames.add((isIpAddress(host) ? "ip:" : "dns:") + host);
            }

            generateKeyPair("kafka-broker", "CN=localhost, OU=Camel, O=Apache",
                    "SAN=" + String.join(",", subjectAlternativeNames), BROKER_KEYSTORE);
            trust("kafka-broker", BROKER_KEYSTORE, CLIENT_TRUSTSTORE);

            if (clientAuthentication) {
                generateKeyPair("camel-client", "CN=camel-client, OU=Camel, O=Apache", null, CLIENT_KEYSTORE);
                trust("camel-client", CLIENT_KEYSTORE, BROKER_TRUSTSTORE);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to generate the key stores for the Kafka SSL listener", e);
        }
    }

    private static boolean isIpAddress(String host) {
        return host.contains(":") || host.matches("[0-9.]+");
    }

    private void generateKeyPair(String alias, String distinguishedName, String extension, String keystore)
            throws IOException {
        List<String> args = new ArrayList<>(
                List.of("-genkeypair", "-alias", alias, "-keyalg", "RSA", "-keysize", "2048", "-validity", "2",
                        "-dname", distinguishedName));
        if (extension != null) {
            args.add("-ext");
            args.add(extension);
        }
        args.addAll(storeArgs(keystore));
        args.add("-keypass");
        args.add(STORE_PASSWORD);
        keytool(args);
    }

    private void trust(String alias, String keystore, String truststore) throws IOException {
        String certificate = alias + ".crt";
        List<String> export = new ArrayList<>(List.of("-exportcert", "-rfc", "-alias", alias, "-file", certificate));
        export.addAll(storeArgs(keystore));
        keytool(export);

        List<String> importCert
                = new ArrayList<>(List.of("-importcert", "-noprompt", "-alias", alias, "-file", certificate));
        importCert.addAll(storeArgs(truststore));
        keytool(importCert);
    }

    private static List<String> storeArgs(String store) {
        return List.of("-keystore", store, "-storetype", STORE_TYPE, "-storepass", STORE_PASSWORD);
    }

    private void keytool(List<String> args) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
        command.addAll(args);

        Process process = new ProcessBuilder(command)
                .directory(storeDirectory.toFile())
                .redirectErrorStream(true)
                .start();
        try {
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("keytool " + args.get(0) + " did not complete within 60 seconds");
            }
            if (process.exitValue() != 0) {
                throw new IOException(
                        "keytool " + args.get(0) + " failed with exit code " + process.exitValue() + ": "
                                      + output);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("Interrupted while running keytool " + args.get(0), e);
        }
    }

    private void deleteStores() {
        if (storeDirectory == null) {
            return;
        }
        try (Stream<Path> files = Files.walk(storeDirectory)) {
            files.sorted(Comparator.reverseOrder()).forEach(file -> {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    LOG.warn("Unable to delete {}: {}", file, e.getMessage());
                }
            });
        } catch (IOException e) {
            LOG.warn("Unable to delete the key stores in {}: {}", storeDirectory, e.getMessage());
        }
        storeDirectory = null;
    }
}
