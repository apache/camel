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
package org.apache.camel.component.docker;

import java.io.IOException;
import java.net.InetAddress;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.jaxrs.JerseyDockerCmdExecFactory;
import com.github.dockerjava.netty.NettyDockerCmdExecFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.verify;

/**
 * Verifies that the Jersey factory path in {@link DockerClientFactory} correctly wires pool and timeout settings
 * without throwing {@link NoSuchMethodError} or {@link IllegalArgumentException}.
 */
class DockerClientFactoryJerseyTest {

    private DockerClient client;

    @AfterEach
    void closeClient() throws IOException {
        if (client != null) {
            client.close();
        }
    }

    @Test
    void jerseyFactoryRespectsPoolSettings() {
        DockerConfiguration config = new DockerConfiguration();
        config.setHost(InetAddress.getLoopbackAddress().getHostAddress());
        config.setPort(2375);
        config.setCmdExecFactory(JerseyDockerCmdExecFactory.class.getName());
        config.setMaxTotalConnections(42);
        config.setMaxPerRouteConnections(7);
        config.setRequestTimeout(5000);

        // the factory is built and configured: the client is created even though the daemon is not running
        client = DockerClientFactory.getDockerClient(new DockerComponent(), config, null);

        assertNotNull(client, "The Docker client should be created with Jersey factory and pool settings");
    }

    @Test
    void jerseyFactoryReceivesPoolAndTimeoutCalls() {
        DockerConfiguration config = new DockerConfiguration();
        config.setHost(InetAddress.getLoopbackAddress().getHostAddress());
        config.setPort(2375);
        config.setCmdExecFactory(JerseyDockerCmdExecFactory.class.getName());
        config.setMaxTotalConnections(42);
        config.setMaxPerRouteConnections(7);
        config.setRequestTimeout(5000);

        try (MockedConstruction<JerseyDockerCmdExecFactory> mocked = Mockito.mockConstruction(
                JerseyDockerCmdExecFactory.class,
                Mockito.withSettings().defaultAnswer(Answers.RETURNS_SELF))) {
            client = DockerClientFactory.getDockerClient(new DockerComponent(), config, null);

            JerseyDockerCmdExecFactory factory = mocked.constructed().get(0);
            verify(factory).withMaxTotalConnections(42);
            verify(factory).withMaxPerRouteConnections(7);
            verify(factory).withReadTimeout(5000);
            verify(factory).withConnectTimeout(5000);
        }
    }

    @Test
    void nettyFactoryReceivesTimeoutCalls() {
        DockerConfiguration config = new DockerConfiguration();
        config.setHost(InetAddress.getLoopbackAddress().getHostAddress());
        config.setPort(2375);
        // NettyDockerCmdExecFactory is the default; set it explicitly to be clear
        config.setCmdExecFactory(NettyDockerCmdExecFactory.class.getName());
        config.setRequestTimeout(3000);

        try (MockedConstruction<NettyDockerCmdExecFactory> mocked = Mockito.mockConstruction(
                NettyDockerCmdExecFactory.class,
                Mockito.withSettings().defaultAnswer(Answers.RETURNS_SELF))) {
            client = DockerClientFactory.getDockerClient(new DockerComponent(), config, null);

            NettyDockerCmdExecFactory factory = mocked.constructed().get(0);
            verify(factory).withConnectTimeout(3000);
            verify(factory).withReadTimeout(3000);
        }
    }
}
