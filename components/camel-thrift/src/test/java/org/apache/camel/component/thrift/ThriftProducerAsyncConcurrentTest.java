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
package org.apache.camel.component.thrift;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A Thrift async client makes one call at a time: concurrent exchanges of the asynchronous producer wait for their
 * turn, and each gets the reply of its own call.
 */
public class ThriftProducerAsyncConcurrentTest extends ThriftProducerBaseTest {

    private static final int CALLS = 200;

    @Test
    public void testConcurrentCallsGetTheirOwnReply() throws Exception {
        List<CompletableFuture<Object>> replies = new ArrayList<>();
        for (int i = 0; i < CALLS; i++) {
            replies.add(template.asyncRequestBody("direct:thrift-add", List.of(i, THRIFT_TEST_NUM2)));
        }
        for (int i = 0; i < CALLS; i++) {
            assertEquals(i + THRIFT_TEST_NUM2, replies.get(i).get(30, TimeUnit.SECONDS));
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:thrift-add")
                        .to("thrift://localhost:" + thriftTestPort
                            + "/org.apache.camel.component.thrift.generated.Calculator?method=add");
            }
        };
    }
}
