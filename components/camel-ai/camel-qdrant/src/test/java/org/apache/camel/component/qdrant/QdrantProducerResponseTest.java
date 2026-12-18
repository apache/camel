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
import io.qdrant.client.grpc.Points;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static io.qdrant.client.PointIdFactory.id;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * A response that the producer fails to read, such as a status that a newer server sends and this client does not know,
 * fails the exchange instead of leaving it waiting. The client answers without a server.
 */
public class QdrantProducerResponseTest extends CamelTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();

        QdrantClient client = new QdrantClient(QdrantGrpcClient.newBuilder("localhost", 6334, false).build()) {
            @Override
            public ListenableFuture<Points.UpdateResult> upsertAsync(Points.UpsertPoints request) {
                return Futures.immediateFuture(Points.UpdateResult.newBuilder()
                        .setOperationId(1)
                        .setStatusValue(99)
                        .build());
            }
        };
        context.getComponent(Qdrant.SCHEME, QdrantComponent.class).getConfiguration().setClient(client);

        return context;
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    public void unknownStatusFailsTheExchange() {
        Exchange result = fluentTemplate.to("qdrant:test?action=UPSERT")
                .withBody(Points.PointStruct.newBuilder()
                        .setId(id(1))
                        .setVectors(VectorsFactory.vectors(List.of(0.1f, 0.2f)))
                        .build())
                .request(Exchange.class);

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class);
    }
}
