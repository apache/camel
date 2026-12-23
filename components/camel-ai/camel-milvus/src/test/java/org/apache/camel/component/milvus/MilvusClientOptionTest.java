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
import io.milvus.param.R;
import io.milvus.param.dml.InsertParam;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The client option: a MilvusClient bean in the registry is autowired, and the option can be set on the endpoint.
 */
public class MilvusClientOptionTest extends CamelTestSupport {

    private final List<String> calls = new ArrayList<>();

    @BindToRegistry("myClient")
    private final MilvusClient client = stubClient("autowired", calls);

    @Test
    public void autowiredClient() {
        assertThat(context.getComponent(Milvus.SCHEME, MilvusComponent.class).getConfiguration().getClient())
                .isSameAs(client);

        Exchange result = fluentTemplate.to("milvus:test?action=INSERT")
                .withBody(insertParam())
                .request(Exchange.class);

        assertThat(result.getException()).isNull();
        assertThat(calls).containsExactly("autowired:insert");
    }

    @Test
    public void clientOnTheEndpoint() {
        context.getRegistry().bind("otherClient", stubClient("endpoint", calls));

        Exchange result = fluentTemplate.to("milvus:test?action=INSERT&client=#otherClient")
                .withBody(insertParam())
                .request(Exchange.class);

        assertThat(result.getException()).isNull();
        assertThat(calls).containsExactly("endpoint:insert");
    }

    private static MilvusClient stubClient(String name, List<String> calls) {
        return (MilvusClient) Proxy.newProxyInstance(MilvusClientOptionTest.class.getClassLoader(),
                new Class<?>[] { MilvusClient.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "insert" -> {
                        calls.add(name + ":insert");
                        yield R.success(MutationResult.getDefaultInstance());
                    }
                    case "close" -> null;
                    case "toString" -> name;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static InsertParam insertParam() {
        return InsertParam.newBuilder()
                .withCollectionName("test")
                .withFields(List.of(new InsertParam.Field("id", List.of(1L))))
                .build();
    }
}
