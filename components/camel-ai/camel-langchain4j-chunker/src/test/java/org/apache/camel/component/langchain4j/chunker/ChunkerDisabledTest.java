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
package org.apache.camel.component.langchain4j.chunker;

import java.util.concurrent.atomic.AtomicInteger;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentParser;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A disabled chunker leaves the body as it is: the processor factory of the module keeps the disabled option, which
 * Camel's own reifiers set.
 */
class ChunkerDisabledTest extends CamelTestSupport {

    private final AtomicInteger parsed = new AtomicInteger();

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("countingParser", (DocumentParser) stream -> {
            parsed.incrementAndGet();
            return Document.from("parsed");
        });
    }

    @Test
    void aDisabledChunkerKeepsTheBody() {
        byte[] body = "One red fox. Two red foxes.".getBytes();
        assertThat(template.requestBody("direct:disabled", body)).isSameAs(body);
        assertThat(parsed).hasValue(0);
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:disabled")
                        .chunk(chunker().recursive().maxSegmentSize(10).parser("#countingParser").end()).disabled();
            }
        };
    }
}
