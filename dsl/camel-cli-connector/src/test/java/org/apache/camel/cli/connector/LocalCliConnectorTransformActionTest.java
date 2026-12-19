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
package org.apache.camel.cli.connector;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.CliConnectorFactory;
import org.apache.camel.spi.DataFormat;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The transform action with a data format (CAMEL-24908): it unmarshals, and marshals too, a body given as data (a Map
 * or a List) as a route has it after unmarshal, and answers with the shape of an output that is data.
 */
class LocalCliConnectorTransformActionTest {

    private CamelContext context;
    private LocalCliConnector connector;

    @BeforeEach
    void start() {
        context = new DefaultCamelContext();
        // the action is dispatched here: a connector of the context would poll the {pid} files of other tests
        var disabled = new DefaultCliConnectorFactory();
        disabled.setEnabled(false);
        context.getCamelContextExtension().addContextPlugin(CliConnectorFactory.class, disabled);
        context.getRegistry().bind("lines", new LinesDataFormat());
        context.getErrorRegistry().setEnabled(true);
        context.start();
        connector = new LocalCliConnector(new DefaultCliConnectorFactory()) {
            @Override
            protected CliConnectorTransport createTransport(String name) {
                // the action is dispatched directly: the file transport would poll the {pid} files of other tests
                return new CliConnectorTransport() {
                    @Override
                    public void configure(
                            CamelContext camelContext, CliActionDispatcher dispatcher,
                            CliSnapshotProducer snapshots, Runnable shutdown) {
                    }

                    @Override
                    public void start() {
                    }

                    @Override
                    public void stop() {
                    }
                };
            }
        };
        connector.setCamelContext(context);
        connector.start();
    }

    @AfterEach
    void stop() {
        connector.stop();
        context.stop();
    }

    @Test
    void unmarshalAnswersWithTheShapeOfTheData() throws Exception {
        JsonObject answer = transform(request("unmarshal", "a\nb"));

        assertThat(answer.getString("status")).as(answer.toJson()).isEqualTo("success");
        assertThat(answer.getString("bodyShape")).isEqualTo("a List of 2 elements, each a String");
        assertThat(answer.getString("bodyJson")).isEqualTo("[\"a\",\"b\"]");
        JsonObject message = answer.getMap("message");
        JsonObject body = message.getMap("body");
        assertThat(body.getString("type")).isEqualTo("java.util.ArrayList");
    }

    @Test
    void marshalTakesTheBodyAsData() throws Exception {
        JsonObject request = request("marshal", "[\"a\",\"b\"]");
        request.put("data", new JsonArray(List.of("a", "b")));

        JsonObject answer = transform(request);

        assertThat(answer.getString("status")).as(answer.toJson()).isEqualTo("success");
        assertThat(answer.get("bodyShape")).isNull();
        JsonObject message = answer.getMap("message");
        JsonObject body = message.getMap("body");
        assertThat(body.getString("value")).isEqualTo("a\\nb");
    }

    @Test
    void withoutADirectionItUnmarshals() throws Exception {
        JsonObject request = request(null, "a");

        JsonObject answer = transform(request);

        assertThat(answer.getString("status")).as(answer.toJson()).isEqualTo("success");
        assertThat(answer.getString("bodyShape")).isEqualTo("a List of 1 element, a String");
    }

    /** The AI tool sends a sample body as text: one that starts with file: is not read as a file. */
    @Test
    void aBodyAsTextIsNotAFileToRead() throws Exception {
        JsonObject request = request("unmarshal", "file:/no/such/file.txt");
        request.put("bodyIsText", true);

        JsonObject answer = transform(request);

        assertThat(answer.getString("status")).as(answer.toJson()).isEqualTo("success");
        assertThat(answer.getString("bodyShape")).isEqualTo("a List of 1 element, a String");
    }

    /**
     * A transform that fails is a failed probe of the CLI, not an error of the integration: the error registry does not
     * record it (CAMEL-28611).
     */
    @Test
    void aFailedTransformIsNoErrorOfTheIntegration() throws Exception {
        // marshal takes a List: text fails
        JsonObject answer = transform(request("marshal", "not a list"));

        assertThat(answer.getString("status")).as(answer.toJson()).isEqualTo("failed");
        assertThat(context.getErrorRegistry().size()).isZero();
    }

    private JsonObject transform(JsonObject request) throws Exception {
        AtomicReference<JsonObject> answer = new AtomicReference<>();
        assertThat(connector.dispatchAsync(request, answer::set).get(20, TimeUnit.SECONDS)).isTrue();
        return answer.get();
    }

    private static JsonObject request(String direction, String body) {
        JsonObject request = new JsonObject();
        request.put("action", "transform");
        request.put("dataformat", "lines");
        if (direction != null) {
            request.put("direction", direction);
        }
        request.put("body", body);
        return request;
    }

    /** Text to its lines, and a List back to text, one element a line. */
    private static final class LinesDataFormat extends ServiceSupport implements DataFormat {

        @Override
        public void marshal(Exchange exchange, Object graph, OutputStream stream) throws Exception {
            List<String> lines = new ArrayList<>();
            ((List<?>) graph).forEach(o -> lines.add(String.valueOf(o)));
            stream.write(String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public Object unmarshal(Exchange exchange, InputStream stream) throws Exception {
            return new ArrayList<>(List.of(IOHelper.loadText(stream).strip().split("\n")));
        }
    }
}
