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
package org.apache.camel.component.milvus;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import io.milvus.client.MilvusClient;
import io.milvus.grpc.MutationResult;
import io.milvus.grpc.QueryResults;
import io.milvus.param.R;
import io.milvus.param.RpcStatus;
import io.milvus.param.collection.LoadCollectionParam;
import io.milvus.param.dml.DeleteParam;
import io.milvus.param.dml.QueryParam;
import io.milvus.param.highlevel.dml.SearchSimpleParam;
import io.milvus.param.highlevel.dml.response.SearchResponse;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SEARCH, QUERY and DELETE load the collection that the request names, not the collection of the endpoint, and fail
 * when Milvus does not load it. A stub client records the calls, so no Milvus server is needed.
 */
public class MilvusLoadCollectionTest extends CamelTestSupport {

    private final List<LoadCollectionParam> loads = new ArrayList<>();
    private final List<String> calls = new ArrayList<>();
    private volatile boolean loadFails;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        MilvusClient client = (MilvusClient) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] { MilvusClient.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "loadCollection" -> {
                        loads.add((LoadCollectionParam) args[0]);
                        yield loadFails
                                ? R.failed(R.Status.CollectionNotExists, "collection not found")
                                : R.success(new RpcStatus(RpcStatus.SUCCESS_MSG));
                    }
                    case "search" -> {
                        calls.add("search");
                        yield R.success(SearchResponse.builder().build());
                    }
                    case "query" -> {
                        calls.add("query");
                        yield R.success(QueryResults.getDefaultInstance());
                    }
                    case "delete" -> {
                        calls.add("delete");
                        yield R.success(MutationResult.getDefaultInstance());
                    }
                    case "close" -> null;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        context.getComponent(Milvus.SCHEME, MilvusComponent.class).getConfiguration().setClient(client);
        return context;
    }

    @Test
    public void searchLoadsTheCollectionOfTheRequest() {
        Exchange result = fluentTemplate.to("milvus:endpointCollection?action=SEARCH")
                .withBody(SearchSimpleParam.newBuilder()
                        .withCollectionName("requestCollection")
                        .withVectors(List.of(List.of(0.1f, 0.2f)))
                        .build())
                .request(Exchange.class);

        assertThat(result.getException()).isNull();
        assertThat(loads).singleElement().satisfies(load -> {
            assertThat(load.getCollectionName()).isEqualTo("requestCollection");
            assertThat(load.getDatabaseName()).isNull();
        });
        assertThat(calls).containsExactly("search");
    }

    @Test
    public void queryLoadsTheCollectionAndDatabaseOfTheRequest() {
        Exchange result = fluentTemplate.to("milvus:endpointCollection?action=QUERY")
                .withBody(QueryParam.newBuilder()
                        .withDatabaseName("requestDatabase")
                        .withCollectionName("requestCollection")
                        .withExpr("id > 0")
                        .build())
                .request(Exchange.class);

        assertThat(result.getException()).isNull();
        assertThat(loads).singleElement().satisfies(load -> {
            assertThat(load.getCollectionName()).isEqualTo("requestCollection");
            assertThat(load.getDatabaseName()).isEqualTo("requestDatabase");
        });
        assertThat(calls).containsExactly("query");
    }

    @Test
    public void deleteLoadsTheCollectionOfTheRequest() {
        Exchange result = fluentTemplate.to("milvus:endpointCollection?action=DELETE")
                .withBody(DeleteParam.newBuilder()
                        .withCollectionName("requestCollection")
                        .withExpr("id in [1]")
                        .build())
                .request(Exchange.class);

        assertThat(result.getException()).isNull();
        assertThat(loads).singleElement()
                .extracting(LoadCollectionParam::getCollectionName).isEqualTo("requestCollection");
        assertThat(calls).containsExactly("delete");
    }

    @Test
    public void failedLoadFailsTheExchange() {
        loadFails = true;

        Exchange result = fluentTemplate.to("milvus:endpointCollection?action=SEARCH")
                .withBody(SearchSimpleParam.newBuilder()
                        .withCollectionName("requestCollection")
                        .withVectors(List.of(List.of(0.1f, 0.2f)))
                        .build())
                .request(Exchange.class);

        assertThat(result.getException())
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("requestCollection")
                .hasMessageContaining("collection not found");
        assertThat(calls).isEmpty();
    }
}
