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
package org.apache.camel.component.cxf.jaxws;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.net.ssl.HostnameVerifier;

import org.apache.camel.CamelContext;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The sslContextParameters and hostnameVerifier options only configure the producer. A user who sets them on a consumer
 * expects the server to use them, so the consumer must say that it does not.
 */
class CxfConsumerProducerOnlyOptionsTest extends CamelTestSupport {
    private static AvailablePortFinder.Port port;

    private final List<LogEvent> events = new CopyOnWriteArrayList<>();
    private final SSLContextParameters globalSsl = new SSLContextParameters();
    private AbstractAppender captor;
    private Logger logger;

    @BeforeAll
    static void allocatePort() {
        port = AvailablePortFinder.find();
    }

    @AfterAll
    static void releasePort() {
        if (port != null) {
            port.release();
        }
    }

    @BeforeEach
    void captureLog() {
        captor = new AbstractAppender("CxfConsumerProducerOnlyOptionsTest", null, null, false, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                events.add(event.toImmutable());
            }
        };
        captor.start();
        logger = (Logger) LogManager.getLogger(CxfConsumer.class);
        logger.addAppender(captor);
    }

    @AfterEach
    void stopCapture() {
        if (logger != null) {
            logger.removeAppender(captor);
        }
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.setSSLContextParameters(globalSsl);
        context.getRegistry().bind("ssl", new SSLContextParameters());
        context.getRegistry().bind("verifier", (HostnameVerifier) (hostname, session) -> true);
        return context;
    }

    private List<String> warningsOfConsumer(String options) throws Exception {
        return warningsOf("cxf://http://localhost:" + port.getPort() + "/CxfConsumerProducerOnlyOptionsTest"
                          + "?serviceClass=org.apache.camel.component.cxf.jaxws.HelloService" + options);
    }

    private List<String> warningsOf(String uri) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(uri).to("mock:result");
            }
        });
        // the logger is shared by the JVM: only count the warnings about the endpoints of this test
        return events.stream()
                .filter(e -> e.getLevel().isMoreSpecificThan(Level.WARN))
                .map(e -> e.getMessage().getFormattedMessage())
                .filter(m -> m.contains("CxfConsumerProducerOnlyOptionsTest"))
                .toList();
    }

    private CxfEndpoint bindEndpoint() {
        CxfEndpoint endpoint = new CxfEndpoint();
        endpoint.setAddress("http://localhost:" + port.getPort() + "/CxfConsumerProducerOnlyOptionsTest");
        endpoint.setServiceClass(HelloService.class);
        context.getRegistry().bind("CxfConsumerProducerOnlyOptionsTest", endpoint);
        return endpoint;
    }

    private void useGlobalSslContextParameters() {
        ((SSLContextParametersAware) context.getComponent("cxf")).setUseGlobalSslContextParameters(true);
    }

    private static void assertReported(List<String> warnings, boolean ssl, boolean verifier) {
        assertEquals(1, warnings.size(), "warnings: " + warnings);
        // the endpoint URI in the message also has the options, as name=value
        String options = warnings.get(0).substring(warnings.get(0).indexOf("does not use the option(s)"));
        assertEquals(ssl, options.contains("sslContextParameters"), options);
        assertEquals(verifier, options.contains("hostnameVerifier"), options);
    }

    @Test
    void sslContextParametersIsReported() throws Exception {
        assertReported(warningsOfConsumer("&sslContextParameters=#ssl"), true, false);
    }

    @Test
    void hostnameVerifierIsReported() throws Exception {
        assertReported(warningsOfConsumer("&hostnameVerifier=#verifier"), false, true);
    }

    @Test
    void bothOptionsAreReportedInOneWarning() throws Exception {
        assertReported(warningsOfConsumer("&sslContextParameters=#ssl&hostnameVerifier=#verifier"), true, true);
    }

    @Test
    void consumerWithoutTheOptionsIsNotReported() throws Exception {
        assertEquals(List.of(), warningsOfConsumer(""));
    }

    @Test
    void globalSslContextParametersAreNotReported() throws Exception {
        useGlobalSslContextParameters();
        assertEquals(List.of(), warningsOfConsumer(""));
        // the endpoint did get the global parameters
        assertTrue(context.getEndpoints().stream()
                .anyMatch(e -> e instanceof CxfEndpoint cxf && cxf.getSslContextParameters() == globalSsl));
    }

    @Test
    void hostnameVerifierIsReportedWithGlobalSslContextParameters() throws Exception {
        useGlobalSslContextParameters();
        assertReported(warningsOfConsumer("&hostnameVerifier=#verifier"), false, true);
    }

    @Test
    void sslContextParametersOfTheEndpointIsReportedWithGlobalSslContextParameters() throws Exception {
        useGlobalSslContextParameters();
        assertReported(warningsOfConsumer("&sslContextParameters=#ssl"), true, false);
    }

    @Test
    void globalSslContextParametersAreNotReportedForEndpointBean() throws Exception {
        useGlobalSslContextParameters();
        CxfEndpoint endpoint = bindEndpoint();
        assertEquals(List.of(), warningsOf("cxf:bean:CxfConsumerProducerOnlyOptionsTest"));
        assertSame(globalSsl, endpoint.getSslContextParameters());
    }

    @Test
    void sslContextParametersOfEndpointBeanIsReported() throws Exception {
        useGlobalSslContextParameters();
        bindEndpoint().setSslContextParameters(new SSLContextParameters());
        assertReported(warningsOf("cxf:bean:CxfConsumerProducerOnlyOptionsTest"), true, false);
    }
}
