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
package org.apache.camel.component.spring.ws;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import javax.xml.stream.XMLInputFactory;
import javax.xml.transform.Result;
import javax.xml.transform.Source;
import javax.xml.transform.sax.SAXSource;
import javax.xml.transform.stax.StAXSource;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import org.xml.sax.InputSource;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.tck.TestObservationRegistry;
import io.micrometer.observation.tck.TestObservationRegistryAssert;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ws.WebServiceMessage;
import org.springframework.ws.WebServiceMessageFactory;
import org.springframework.ws.client.WebServiceIOException;
import org.springframework.ws.client.WebServiceTransportException;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.client.core.observation.DefaultSoapClientObservationConvention;
import org.springframework.ws.soap.client.SoapFaultClientException;
import org.springframework.ws.soap.saaj.SaajSoapMessageFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The observations that Spring WS records for the requests of the producer. The requests go over HTTP, with the default
 * message sender and message factory.
 */
public class ProducerObservationTest {

    private static final String OBSERVATION = "soap.client.requests";
    private static final String NAMESPACE = "http://www.stockquotes.edu/";
    private static final String REQUEST = "<GetQuote xmlns=\"" + NAMESPACE + "\"><symbol>GOOG</symbol></GetQuote>";
    private static final String RESPONSE = envelope("<GetQuoteResponse xmlns=\"" + NAMESPACE + "\"/>");
    private static final String FAULT = envelope(
            "<soapenv:Fault><faultcode>soapenv:Server</faultcode><faultstring>No quote</faultstring></soapenv:Fault>");

    private static final String FAULT_WITHOUT_CODE = envelope(
            "<soapenv:Fault><faultstring>No quote</faultstring></soapenv:Fault>");

    private final TestObservationRegistry observations = TestObservationRegistry.create();
    private final AtomicReference<String> received = new AtomicReference<>();
    private final CamelContext context = new DefaultCamelContext();
    private ProducerTemplate template;
    private HttpServer server;
    private String address;

    @BeforeEach
    public void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/quote", exchange -> reply(exchange, 200, "text/xml", RESPONSE));
        server.createContext("/fault", exchange -> reply(exchange, 500, "text/xml", FAULT));
        server.createContext("/codeless", exchange -> reply(exchange, 500, "text/xml", FAULT_WITHOUT_CODE));
        server.createContext("/unavailable", exchange -> reply(exchange, 503, "text/plain", "Unavailable"));
        server.createContext("/broken", HttpExchange::close);
        server.start();
        address = "spring-ws:http://127.0.0.1:" + server.getAddress().getPort();
        context.start();
        template = context.createProducerTemplate();
    }

    @AfterEach
    public void tearDown() throws Exception {
        template.close();
        context.close();
        server.stop(0);
    }

    @Test
    public void componentOption() {
        observeAllEndpoints();

        send("/quote?soapAction=http://www.stockquotes.edu/Action", REQUEST);

        TestObservationRegistryAssert.assertThat(observations).hasSingleObservationThat()
                .hasNameEqualTo(OBSERVATION)
                .hasContextualNameEqualTo("soap GetQuote")
                .hasBeenStarted().hasBeenStopped()
                .hasLowCardinalityKeyValue("outcome", "SUCCESS")
                .hasLowCardinalityKeyValue("exception", "none")
                .hasLowCardinalityKeyValue("fault.code", "none")
                .hasLowCardinalityKeyValue("namespace", NAMESPACE)
                .hasLowCardinalityKeyValue("operation.name", "GetQuote")
                .hasLowCardinalityKeyValue("protocol", "http")
                .hasLowCardinalityKeyValue("soap.action", "http://www.stockquotes.edu/Action")
                .doesNotHaveError();
    }

    @Test
    public void addressOfTheHeaderIsRecorded() {
        observeAllEndpoints();
        String uri = address.substring("spring-ws:".length()) + "/quote?customer=42";

        template.requestBodyAndHeader(address + "/fault", REQUEST, SpringWebserviceConstants.SPRING_WS_ENDPOINT_URI, uri);

        assertRecorded(observations);
        TestObservationRegistryAssert.assertThat(observations).hasSingleObservationThat()
                .hasHighCardinalityKeyValue("uri", uri);
    }

    @Test
    public void soapFault() {
        observeAllEndpoints();

        assertThatThrownBy(() -> send("/fault", REQUEST))
                .isInstanceOf(CamelExecutionException.class)
                .hasCauseInstanceOf(SoapFaultClientException.class);

        TestObservationRegistryAssert.assertThat(observations).hasSingleObservationThat()
                .hasNameEqualTo(OBSERVATION)
                .hasBeenStopped()
                .hasLowCardinalityKeyValue("outcome", "FAULT")
                .hasLowCardinalityKeyValue("exception", "SoapFaultClientException")
                .hasLowCardinalityKeyValue("fault.code", "{http://schemas.xmlsoap.org/soap/envelope/}Server")
                .hasLowCardinalityKeyValue("operation.name", "GetQuote")
                .hasHighCardinalityKeyValue("fault.reason", "No quote");
    }

    @Test
    public void httpError() {
        observeAllEndpoints();

        assertThatThrownBy(() -> send("/unavailable", REQUEST))
                .isInstanceOf(CamelExecutionException.class)
                .hasCauseInstanceOf(WebServiceTransportException.class);

        assertTransportFailure("WebServiceTransportException");
    }

    @Test
    public void connectionFailure() {
        observeAllEndpoints();

        assertThatThrownBy(() -> send("/broken", REQUEST))
                .isInstanceOf(CamelExecutionException.class)
                .hasCauseInstanceOf(WebServiceIOException.class);

        assertTransportFailure("SocketException");
    }

    /**
     * An application that has a registry for other purposes must not get another behavior of its requests.
     */
    @Test
    public void registryOfTheCamelRegistryIsNotUsedByDefault() {
        context.getRegistry().bind("observations", observations);

        send("/quote", REQUEST);

        assertNothingRecorded(observations);
        assertThat(templateOf("/quote").getObservationRegistry()).isSameAs(ObservationRegistry.NOOP);
    }

    /**
     * An observation reads the code of the fault, which fails with a NullPointerException in place of the SOAP fault.
     */
    @Test
    public void soapFaultWithoutCodeByDefault() {
        context.getRegistry().bind("observations", observations);

        assertThatThrownBy(() -> send("/codeless", REQUEST))
                .isInstanceOf(CamelExecutionException.class)
                .hasCauseInstanceOf(SoapFaultClientException.class);
    }

    /**
     * An observation reads the payload of such a message, and the request is then sent without it.
     */
    @Test
    public void oneTimeMessageByDefault() {
        context.getRegistry().bind("observations", observations);
        context.getRegistry().bind("messageFactory", new CustomMessageFactory());

        send("/quote?messageFactory=#messageFactory", REQUEST);

        assertThat(received.get()).isEqualTo(REQUEST);
    }

    @Test
    public void endpointOption() {
        context.getRegistry().bind("observations", observations);

        send("/quote?observationRegistry=#observations", REQUEST);
        send("/quote", REQUEST);

        assertRecorded(observations);
    }

    @Test
    public void endpointOptionReplacesTheRegistryOfTheComponent() {
        TestObservationRegistry other = TestObservationRegistry.create();
        context.getRegistry().bind("other", other);
        observeAllEndpoints();

        send("/quote?observationRegistry=#other", REQUEST);

        assertRecorded(other);
        assertNothingRecorded(observations);
    }

    @Test
    public void noopOnTheEndpointTurnsTheObservationOff() {
        context.getRegistry().bind("noop", ObservationRegistry.NOOP);
        observeAllEndpoints();

        send("/quote?observationRegistry=#noop", REQUEST);

        assertNothingRecorded(observations);
    }

    @Test
    public void templateOfTheUserWithoutRegistryStaysAsItIs() {
        WebServiceTemplate userTemplate = new WebServiceTemplate();
        context.getRegistry().bind("userTemplate", userTemplate);
        observeAllEndpoints();

        send("/quote?webServiceTemplate=#userTemplate", REQUEST);

        assertNothingRecorded(observations);
        assertThat(userTemplate.getObservationRegistry()).isSameAs(ObservationRegistry.NOOP);
        assertThat(userTemplate.getObservationConvention()).isNull();
    }

    @Test
    public void templateOfTheUserKeepsItsRegistryAndConvention() {
        TestObservationRegistry own = TestObservationRegistry.create();
        WebServiceTemplate userTemplate = new WebServiceTemplate();
        userTemplate.setObservationRegistry(own);
        userTemplate.setObservationConvention(new DefaultSoapClientObservationConvention("my.requests"));
        context.getRegistry().bind("userTemplate", userTemplate);
        observeAllEndpoints();

        send("/quote?webServiceTemplate=#userTemplate", REQUEST);

        assertNothingRecorded(observations);
        TestObservationRegistryAssert.assertThat(own).hasSingleObservationThat().hasNameEqualTo("my.requests");
    }

    @Test
    public void timeoutOptionKeepsTheObservation() {
        // the producer wraps the message sender to apply the timeout
        observeAllEndpoints();

        send("/quote?timeout=20000", REQUEST);

        assertRecorded(observations);
    }

    @Test
    public void inputStreamPayload() {
        assertPayloadIsSentAndObserved(new OneTimeInputStream(REQUEST));
    }

    @Test
    public void streamSourcePayload() {
        assertPayloadIsSentAndObserved(new StreamSource(new OneTimeInputStream(REQUEST)));
    }

    @Test
    public void readerSourcePayload() {
        assertPayloadIsSentAndObserved(new StreamSource(new StringReader(REQUEST)));
    }

    @Test
    public void saxSourcePayload() {
        assertPayloadIsSentAndObserved(new SAXSource(new InputSource(new OneTimeInputStream(REQUEST))));
    }

    @Test
    public void staxSourcePayload() throws Exception {
        assertPayloadIsSentAndObserved(new StAXSource(
                XMLInputFactory.newInstance().createXMLStreamReader(new OneTimeInputStream(REQUEST))));
    }

    /**
     * Spring WS reads the name of the root element from the payload of the request message when it observes. The
     * producer has copied the body to that message by then, so a body that can be read only once is not read a second
     * time.
     */
    private void assertPayloadIsSentAndObserved(Object body) {
        observeAllEndpoints();

        send("/quote", body);

        assertThat(received.get()).contains("GetQuote").contains("<symbol>GOOG</symbol>");
        assertRecorded(observations);
    }

    private void assertTransportFailure(String exception) {
        TestObservationRegistryAssert.assertThat(observations).hasSingleObservationThat()
                .hasNameEqualTo(OBSERVATION)
                .hasBeenStopped()
                .hasLowCardinalityKeyValue("outcome", "ERROR")
                .hasLowCardinalityKeyValue("exception", exception)
                .hasLowCardinalityKeyValue("fault.code", "none")
                .hasLowCardinalityKeyValue("operation.name", "GetQuote");
    }

    private static void assertRecorded(TestObservationRegistry registry) {
        TestObservationRegistryAssert.assertThat(registry).hasSingleObservationThat()
                .hasNameEqualTo(OBSERVATION)
                .hasBeenStopped()
                .hasLowCardinalityKeyValue("outcome", "SUCCESS")
                .hasLowCardinalityKeyValue("operation.name", "GetQuote");
    }

    private static void assertNothingRecorded(TestObservationRegistry registry) {
        TestObservationRegistryAssert.assertThat(registry).doesNotHaveAnyObservation();
    }

    private void observeAllEndpoints() {
        context.getComponent("spring-ws", SpringWebserviceComponent.class).setObservationRegistry(observations);
    }

    private void send(String path, Object body) {
        Source response = template.requestBody(address + path, body, Source.class);
        assertThat(context.getTypeConverter().convertTo(String.class, response)).contains("GetQuoteResponse");
    }

    private WebServiceTemplate templateOf(String path) {
        return context.getEndpoint(address + path, SpringWebserviceEndpoint.class).getConfiguration().getWebServiceTemplate();
    }

    private void reply(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        try (exchange) {
            received.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    private static String envelope(String body) {
        return "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\"><soapenv:Body>" + body
               + "</soapenv:Body></soapenv:Envelope>";
    }

    /**
     * Fails when it is read again after its end, and cannot be reset.
     */
    private static final class OneTimeInputStream extends FilterInputStream {

        private boolean closed;

        OneTimeInputStream(String content) {
            super(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
        }

        @Override
        public int read() throws IOException {
            checkOpen();
            return super.read();
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            checkOpen();
            return super.read(b, off, len);
        }

        @Override
        public boolean markSupported() {
            return false;
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }

        private void checkOpen() throws IOException {
            if (closed) {
                throw new IOException("The stream is read a second time");
            }
        }
    }

    /**
     * Makes request messages of which the payload can be read only once. The response is a message of Spring WS.
     */
    private static final class CustomMessageFactory implements WebServiceMessageFactory {
        private final SaajSoapMessageFactory responses = new SaajSoapMessageFactory();

        private CustomMessageFactory() {
            responses.afterPropertiesSet();
        }

        @Override
        public WebServiceMessage createWebServiceMessage() {
            return new OneTimeMessage();
        }

        @Override
        public WebServiceMessage createWebServiceMessage(InputStream inputStream) throws IOException {
            return responses.createWebServiceMessage(inputStream);
        }
    }

    private static final class OneTimeMessage implements WebServiceMessage {
        private final ByteArrayOutputStream payload = new ByteArrayOutputStream();
        private InputStream stream;

        @Override
        public Source getPayloadSource() {
            return new StreamSource(open());
        }

        @Override
        public Result getPayloadResult() {
            return new StreamResult(payload);
        }

        @Override
        public void writeTo(OutputStream outputStream) throws IOException {
            open().transferTo(outputStream);
        }

        private InputStream open() {
            if (stream == null) {
                stream = new ByteArrayInputStream(payload.toByteArray());
            }
            return stream;
        }
    }
}
