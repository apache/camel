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
package org.apache.camel.component.qdrant;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.QdrantGrpcClient;
import org.apache.camel.BindToRegistry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The client option: a QdrantClient bean in the registry is autowired, and the option can be set on the endpoint. The
 * clients never connect (gRPC connects at the first call), so no server is needed.
 */
public class QdrantClientOptionTest extends CamelTestSupport {

    private static final ManagedChannel CHANNEL = ManagedChannelBuilder.forTarget("unused.invalid").usePlaintext().build();

    @BindToRegistry("myClient")
    private final QdrantClient client = newClient();

    @AfterAll
    public static void shutdownChannel() {
        CHANNEL.shutdownNow();
    }

    @Test
    public void autowiredClient() {
        assertThat(context.getComponent(Qdrant.SCHEME, QdrantComponent.class).getConfiguration().getClient())
                .isSameAs(client);

        QdrantEndpoint endpoint = context.getEndpoint("qdrant:test", QdrantEndpoint.class);
        assertThat(endpoint.getClient()).isSameAs(client);
    }

    @Test
    public void clientOnTheEndpoint() {
        QdrantClient other = newClient();
        context.getRegistry().bind("otherClient", other);

        QdrantEndpoint endpoint = context.getEndpoint("qdrant:test?client=#otherClient", QdrantEndpoint.class);
        assertThat(endpoint.getConfiguration().getClient()).isSameAs(other);
        assertThat(endpoint.getClient()).isSameAs(other);
    }

    private static QdrantClient newClient() {
        // the channel is shared and not shut down when the client closes, so a client of the test never connects
        return new QdrantClient(QdrantGrpcClient.newBuilder(CHANNEL, false).build());
    }
}
