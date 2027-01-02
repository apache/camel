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
package org.apache.camel.component.hazelcast;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import com.hazelcast.client.HazelcastClient;
import com.hazelcast.client.config.ClientConfig;
import com.hazelcast.config.Config;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.component.hazelcast.map.HazelcastMapComponent;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The hazelcastInstanceName option: an endpoint uses the running instance of that name, and fails when there is none
 * instead of using another instance.
 */
class HazelcastInstanceNameTest extends CamelTestSupport {

    private static final String ID = UUID.randomUUID().toString();

    private static HazelcastInstance member;
    private static HazelcastInstance client;

    @BeforeAll
    static void startInstances() {
        member = Hazelcast.newHazelcastInstance(memberConfig("member-" + ID));

        ClientConfig clientConfig = new ClientConfig();
        clientConfig.setInstanceName("client-" + ID);
        clientConfig.setClusterName(member.getConfig().getClusterName());
        clientConfig.getNetworkConfig().addAddress(member.getCluster().getLocalMember().getAddress().getHost() + ":"
                                                   + member.getCluster().getLocalMember().getAddress().getPort());
        clientConfig.getConnectionStrategyConfig().getConnectionRetryConfig().setClusterConnectTimeoutMillis(30000);
        client = HazelcastClient.newHazelcastClient(clientConfig);
    }

    private static Config memberConfig(String name) {
        Config config = new Config();
        config.setInstanceName(name);
        config.setClusterName(name);
        config.getMetricsConfig().setEnabled(false);
        config.getNetworkConfig().getJoin().getMulticastConfig().setEnabled(false);
        config.getNetworkConfig().getJoin().getAutoDetectionConfig().setEnabled(false);
        config.getNetworkConfig().getJoin().getTcpIpConfig().setEnabled(false);
        return config;
    }

    @AfterAll
    static void stopInstances() {
        if (client != null) {
            client.shutdown();
        }
        if (member != null) {
            member.shutdown();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "node", "client" })
    void unknownNameFailsAlsoWithAnInstanceOnTheComponent(String mode) {
        component(mode).setHazelcastInstance(member);

        IllegalArgumentException e = unknownName("hazelcast-map:foo?hazelcastInstanceName=unknown");
        assertTrue(e.getMessage().contains("unknown"), e.getMessage());
        assertTrue(e.getMessage().contains("hazelcastInstanceName"), e.getMessage());
    }

    @Test
    void unknownNameDoesNotStartAMember() {
        Set<HazelcastInstance> before = Hazelcast.getAllHazelcastInstances();

        unknownName("hazelcast-map:foo?hazelcastInstanceName=unknown");

        // ignore the members that ran before: another test class in this JVM can stop them in the meantime
        Set<HazelcastInstance> started = new HashSet<>(Hazelcast.getAllHazelcastInstances());
        started.removeAll(before);
        assertTrue(started.isEmpty(), () -> "Started: " + started);
    }

    @Test
    void nameOfAMemberIsUnknownInClientMode() {
        component("client").setHazelcastInstance(client);

        unknownName("hazelcast-map:foo?hazelcastInstanceName=" + member.getName());
    }

    @Test
    void knownNameGivesTheInstance() {
        assertSame(member, instanceOf("hazelcast-map:foo?hazelcastInstanceName=" + member.getName()));

        component("client");
        assertSame(client, instanceOf("hazelcast-map:bar?hazelcastInstanceName=" + client.getName()));
    }

    @Test
    void hazelcastInstanceTakesPrecedenceOverTheName() {
        context.getRegistry().bind("myInstance", member);

        assertSame(member, instanceOf("hazelcast-map:foo?hazelcastInstanceName=unknown&hazelcastInstance=#myInstance"));
    }

    @Test
    void emptyNameIsNotSet() {
        component("node").setHazelcastInstance(member);

        assertSame(member, instanceOf("hazelcast-map:foo?hazelcastInstanceName="));
    }

    @Test
    void unknownNameWithAConfigurationStartsTheInstance() {
        String name = "configured-" + ID;
        context.getRegistry().bind("myConfig", memberConfig(name));

        HazelcastInstance started
                = instanceOf("hazelcast-map:foo?hazelcastInstanceName=" + name + "&hazelcastConfig=#myConfig");
        assertEquals(name, started.getName());
        // another endpoint finds it by its name
        assertSame(started, instanceOf("hazelcast-map:bar?hazelcastInstanceName=" + name));
    }

    private HazelcastMapComponent component(String mode) {
        HazelcastMapComponent component = context.getComponent("hazelcast-map", HazelcastMapComponent.class);
        component.setHazelcastMode(mode);
        return component;
    }

    private HazelcastInstance instanceOf(String uri) {
        return context.getEndpoint(uri, HazelcastDefaultEndpoint.class).getHazelcastInstance();
    }

    private IllegalArgumentException unknownName(String uri) {
        ResolveEndpointFailedException e
                = assertThrows(ResolveEndpointFailedException.class, () -> context.getEndpoint(uri));
        return assertInstanceOf(IllegalArgumentException.class, e.getCause());
    }
}
