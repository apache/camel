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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentParser;
import dev.langchain4j.data.segment.TextSegment;
import org.apache.camel.CamelContext;
import org.apache.camel.spi.Registry;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Routes of the XML DSL, with each option, a parser bean and property placeholders.
 */
class ChunkerXmlDslTest extends CamelTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        Properties properties = new Properties();
        properties.setProperty("chunk.size", "32");
        properties.setProperty("chunk.overlap", "14");
        context.getPropertiesComponent().setInitialProperties(properties);
        return context;
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("myParser", (DocumentParser) stream -> {
            try {
                return Document.from(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @Test
    void xmlRoutes() throws Exception {
        PluginHelper.getRoutesLoader(context).loadRoutes(ResourceHelper.fromString("chunker.xml", """
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                    <route>
                        <from uri="direct:xml"/>
                        <chunker id="myChunker">
                            <recursive maxSegmentSize="{{chunk.size}}" maxOverlap="{{chunk.overlap}}"/>
                        </chunker>
                    </route>
                    <route>
                        <from uri="direct:xmlParsed"/>
                        <chunker>
                            <sentence maxSegmentSize="32" parser="#myParser" textSegments="true"/>
                        </chunker>
                    </route>
                </routes>
                """));

        assertThat(template.requestBody("direct:xml", ChunkerSplittersTest.FOXES, List.class)).containsExactly(
                "One red fox. Two red foxes.", "Two red foxes. Three red foxes.", "Four red foxes.");
        List<?> segments = template.requestBody("direct:xmlParsed",
                ChunkerSplittersTest.FOXES.getBytes(StandardCharsets.UTF_8), List.class);
        assertThat(segments).extracting(s -> ((TextSegment) s).text())
                .containsExactly("One red fox. Two red foxes.", "Three red foxes. Four red foxes.");
        assertThat(context.getProcessor("myChunker")).isInstanceOf(ChunkerProcessor.class);
    }
}
