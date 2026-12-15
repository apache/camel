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
package org.apache.camel.test.infra.cassandra.services;

import org.apache.camel.spi.annotations.InfraService;
import org.apache.camel.test.infra.cassandra.common.CassandraProperties;
import org.apache.camel.test.infra.common.LocalPropertyResolver;
import org.apache.camel.test.infra.common.services.ContainerEnvironmentUtil;
import org.apache.camel.test.infra.common.services.ContainerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.cassandra.CassandraContainer;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;

/**
 * A service for a local instance of Apache Cassandra running with TestContainers
 */
@InfraService(service = CassandraInfraService.class,
              description = "Apache Cassandra is a distributed NoSQL database",
              serviceAlias = { "cassandra" })
public class CassandraLocalContainerInfraService implements CassandraInfraService, ContainerService<CassandraContainer> {
    private static final Logger LOG = LoggerFactory.getLogger(CassandraLocalContainerInfraService.class);

    /**
     * The cqlsh of the container, which executes the init script and the readiness query, gives up a statement after 10
     * seconds by default. On slow hosts (such as the ppc64le CI nodes) a schema change (CREATE TABLE) can take longer,
     * and cqlsh then reports an "OperationTimedOut" although Cassandra completes the statement.
     */
    private static final String CQLSHRC = "[connection]\nrequest_timeout = 120\n";
    private static final String CQLSHRC_LOCATION = "/root/.cassandra/cqlshrc";

    private final CassandraContainer container;

    public CassandraLocalContainerInfraService() {
        this(LocalPropertyResolver.getProperty(
                CassandraLocalContainerInfraService.class,
                CassandraProperties.CASSANDRA_CONTAINER));
    }

    public CassandraLocalContainerInfraService(String imageName) {
        container = initContainer(imageName);
        String name = ContainerEnvironmentUtil.containerName(CassandraLocalContainerInfraService.this.getClass());
        if (name != null) {
            container.withCreateContainerCmdModifier(cmd -> cmd.withName(name));
        }
    }

    public CassandraLocalContainerInfraService(CassandraContainer container) {
        this.container = container;
    }

    protected CassandraContainer initContainer(String imageName) {
        class CassandraContainerWithFixedPort extends CassandraContainer {
            public CassandraContainerWithFixedPort(boolean fixedPort) {
                super(DockerImageName.parse(imageName).asCompatibleSubstituteFor("cassandra"));

                ContainerEnvironmentUtil.configurePort(this, fixedPort, 9042);
                withCopyToContainer(Transferable.of(CQLSHRC), CQLSHRC_LOCATION);
            }
        }

        return new CassandraContainerWithFixedPort(ContainerEnvironmentUtil.isFixedPort(this.getClass()));
    }

    @Override
    public int getCQL3Port() {
        return port();
    }

    @Override
    public String getCassandraHost() {
        return hosts();
    }

    @Override
    public String hosts() {
        return container.getHost();
    }

    @Override
    public int port() {
        return container.getContactPoint().getPort();
    }

    @Override
    public void registerProperties() {
        System.setProperty(CassandraProperties.CASSANDRA_HOST, getCassandraHost());
        System.setProperty(CassandraProperties.CASSANDRA_CQL3_PORT, String.valueOf(getCQL3Port()));
    }

    @Override
    public void initialize() {
        container.start();

        registerProperties();
        LOG.info("Cassandra server running at address {}", getCQL3Endpoint());
    }

    @Override
    public void shutdown() {
        LOG.info("Stopping the Cassandra container");
        container.stop();
    }

    @Override
    public CassandraContainer getContainer() {
        return container;
    }
}
