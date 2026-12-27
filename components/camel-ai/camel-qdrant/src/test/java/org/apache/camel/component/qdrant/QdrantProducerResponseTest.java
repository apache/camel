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

import java.util.List;
import java.util.concurrent.TimeUnit;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.QdrantGrpcClient;
import io.qdrant.client.VectorsFactory;
import io.qdrant.client.grpc.Common;
import io.qdrant.client.grpc.Points;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static io.qdrant.client.PointIdFactory.id;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * A status that a newer server sends and this client does not know does not fail the exchange, and a response that the
 * producer fails to read fails the exchange instead of leaving it waiting. The client answers without a server.
 */
public class QdrantProducerResponseTest extends CamelTestSupport {

    private QdrantClient client;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();

        // the endpoint does not close a client of the configuration, and no RPC is made, so the port is never used
        client = new QdrantClient(QdrantGrpcClient.newBuilder("localhost", 6334, false).build()) {
            @Override
            public ListenableFuture<Points.UpdateResult> upsertAsync(Points.UpsertPoints request) {
                return Futures.immediateFuture(Points.UpdateResult.newBuilder()
                        .setOperationId(1)
                        .setStatusValue(99)
                        .build());
            }

            @Override
            public ListenableFuture<List<Points.RetrievedPoint>> retrieveAsync(
                    String collectionName, List<Common.PointId> ids, Points.WithPayloadSelector payloadSelector,
                    Points.WithVectorsSelector vectorsSelector, Points.ReadConsistency readConsistency) {
                return Futures.immediateFuture(null);
            }
        };
        context.getComponent(Qdrant.SCHEME, QdrantComponent.class).getConfiguration().setClient(client);

        return context;
    }

    @AfterEach
    void closeClient() {
        client.close();
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    public void unknownStatusIsReportedAsUnrecognized() {
        Exchange result = fluentTemplate.to("qdrant:test?action=UPSERT")
                .withBody(Points.PointStruct.newBuilder()
                        .setId(id(1))
                        .setVectors(VectorsFactory.vectors(List.of(0.1f, 0.2f)))
                        .build())
                .request(Exchange.class);

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getHeader(QdrantHeaders.OPERATION_STATUS)).isEqualTo("UNRECOGNIZED");
        assertThat(result.getMessage().getHeader(QdrantHeaders.OPERATION_STATUS_VALUE)).isEqualTo(99);
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    public void responseThatCannotBeReadFailsTheExchange() {
        Exchange result = fluentTemplate.to("qdrant:test?action=RETRIEVE")
                .withBody(List.of(id(1)))
                .request(Exchange.class);

        assertThat(result.getException()).isInstanceOf(NullPointerException.class);
    }
}
