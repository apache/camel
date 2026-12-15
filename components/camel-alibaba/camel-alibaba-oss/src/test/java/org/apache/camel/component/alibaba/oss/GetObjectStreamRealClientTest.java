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
package org.apache.camel.component.alibaba.oss;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * getObject with includeBody=false, with the SDK client that the component creates from the options, not a mock. The
 * client sends its requests to a local server on 127.0.0.1, which each test starts and stops. The body is the stream of
 * the object, which a step after getObject can read, also after an enrich. Each template call of this class creates its
 * exchange, and returns after its end, when the stream is closed. Here, a call that asks for a byte[] gets the content,
 * as the template converts the body before that end. The component aborts the stream of a large object when the
 * exchange is done, so the SDK does not read the rest of the object.
 */
class GetObjectStreamRealClientTest extends CamelTestSupport {

    private static final String BUCKET = "test-bucket";
    // more than the 32 KiB that the SDK reads into memory, so that the body is the stream of the connection
    private static final byte[] CONTENT = content(100 * 1024);
    // more than the socket buffers of a connection hold. So the server can write all of it only to a client that
    // reads it
    private static final long LARGE_SIZE = 64L * 1024 * 1024;
    // the bytes that a route reads of the large object
    private static final int START = 1024;

    private FakeOssServer server;
    // the class of the body that the step after getObject or enrich found
    private final List<Class<?>> bodyClasses = new CopyOnWriteArrayList<>();
    // the bytes that the step after getObject or enrich read from that body
    private final List<byte[]> reads = new CopyOnWriteArrayList<>();

    @Override
    protected void setupResources() throws Exception {
        super.setupResources();
        server = new FakeOssServer();
    }

    @Override
    protected void cleanupResources() throws Exception {
        if (server != null) {
            server.close();
        }
        super.cleanupResources();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                String getObject = server.uri(BUCKET) + "&operation=getObject&includeBody=false";

                // stream caching would read the stream into memory
                from("direct:getObject").streamCache(false)
                        .to(getObject)
                        .process(e -> readToTheEnd(e.getIn().getBody()));

                from("direct:enrich").streamCache(false)
                        .enrich(getObject)
                        .process(e -> readToTheEnd(e.getIn().getBody()));

                from("direct:template")
                        .to(getObject + "&objectName=a.bin");

                from("direct:readStart").streamCache(false)
                        .to(getObject)
                        .process(e -> {
                            InputStream stream = e.getIn().getBody(InputStream.class);
                            reads.add(stream.readNBytes(START));
                        });
            }
        };
    }

    @Test
    void stepAfterGetObjectReadsTheStreamToItsEnd() {
        server.putObject(BUCKET, "a.bin", CONTENT);

        send("direct:getObject", "a.bin");

        assertThat(bodyClasses).as("the class of the body after getObject").singleElement()
                .matches(InputStream.class::isAssignableFrom, "an InputStream");
        assertThat(reads).as("the bytes that the step read").singleElement().isEqualTo(CONTENT);
    }

    @Test
    void producerTemplateGetsTheContentAsAByteArray() {
        server.putObject(BUCKET, "a.bin", CONTENT);

        byte[] content = template.requestBody("direct:template", null, byte[].class);

        assertThat(content).as("the content").isEqualTo(CONTENT);
    }

    @Test
    void producerTemplateGetsAStreamThatIsClosedWhenTheCallReturns() {
        server.putObject(BUCKET, "a.bin", CONTENT);

        Object body = template.requestBody("direct:template", (Object) null);

        assertThat(body).as("the body").isNotNull();
        assertThat(body.getClass()).as("the class of the body").matches(InputStream.class::isAssignableFrom, "an InputStream");
        assertThatThrownBy(() -> ((InputStream) body).read()).as("a read of the stream after the call")
                .isInstanceOf(IOException.class);
    }

    @Test
    void stepAfterAnEnrichWithGetObjectReadsTheStreamToItsEnd() {
        server.putObject(BUCKET, "a.bin", CONTENT);

        send("direct:enrich", "a.bin");

        assertThat(bodyClasses).as("the class of the body after the enrich").singleElement()
                .matches(InputStream.class::isAssignableFrom, "an InputStream");
        assertThat(reads).as("the bytes that the step read").singleElement().isEqualTo(CONTENT);
    }

    @Test
    void streamThatTheRouteDidNotReadToItsEndDoesNotReadTheRestOfTheObject() {
        server.putLargeObject(BUCKET, "large.bin", LARGE_SIZE);

        send("direct:readStart", "large.bin");

        assertThat(reads).as("the bytes that the route read").singleElement()
                .satisfies(bytes -> assertThat(bytes).hasSize(START));
        await("the server ends the answer with the object").atMost(20, TimeUnit.SECONDS)
                .until(() -> server.largeAnswers().size() == 1);
        assertThat(server.largeAnswers().get(0)).as("the bytes that the server wrote of the object")
                .isLessThan(LARGE_SIZE);
    }

    private void send(String uri, String objectName) {
        Exchange exchange = template.send(uri, e -> e.getIn().setHeader(OSSHeaders.OBJECT_NAME, objectName));
        assertThat(exchange.getException()).as("the exception of the exchange").isNull();
    }

    private void readToTheEnd(Object body) throws IOException {
        bodyClasses.add(body.getClass());
        if (body instanceof InputStream stream) {
            reads.add(stream.readAllBytes());
        }
    }

    private static byte[] content(int size) {
        byte[] content = new byte[size];
        for (int i = 0; i < size; i++) {
            content[i] = (byte) i;
        }
        return content;
    }
}
