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
package org.apache.camel.component.cxf.jaxrs;

import java.net.HttpCookie;
import java.util.List;

import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.InternalServerErrorException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.component.cxf.common.CxfOperationException;
import org.apache.camel.component.cxf.common.message.CxfConstants;
import org.apache.camel.component.cxf.jaxrs.testbean.CustomException;
import org.apache.camel.http.base.cookie.InstanceCookieHandler;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.cxf.endpoint.Server;
import org.apache.cxf.jaxrs.JAXRSServerFactoryBean;
import org.apache.cxf.jaxrs.client.ResponseExceptionMapper;
import org.apache.cxf.jaxrs.lifecycle.SingletonResourceProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * The exception that the proxy-based client API sets on the exchange is the same with synchronous=true and without it.
 */
public class CxfRsProducerProxyErrorTest extends CamelTestSupport {
    private static AvailablePortFinder.Port port;

    @BindToRegistry("customExceptionMapper")
    private final ResponseExceptionMapper<CustomException> mapper = new CustomResponseExceptionMapper();

    @BindToRegistry("cookies")
    private final InstanceCookieHandler cookies = new InstanceCookieHandler();

    private Server rsServer;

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
    public void startServer() {
        JAXRSServerFactoryBean sf = new JAXRSServerFactoryBean();
        sf.setAddress(address());
        sf.setResourceClasses(ErrorService.class);
        sf.setResourceProvider(ErrorService.class, new SingletonResourceProvider(new ErrorServiceImpl()));
        rsServer = sf.create();
    }

    @AfterEach
    public void stopServer() {
        if (rsServer != null) {
            rsServer.stop();
            rsServer.destroy();
        }
    }

    private static String address() {
        return "http://localhost:" + port.getPort() + "/CxfRsProducerProxyErrorTest";
    }

    private Exchange send(String options, String operation, Object... parameters) {
        return sendTo(address(), options, operation, parameters);
    }

    private Exchange sendTo(String address, String options, String operation, Object... parameters) {
        String uri = "cxfrs://" + address + "?httpClientAPI=false&resourceClasses=" + ErrorService.class.getName() + options;
        return template.send(uri, e -> {
            e.setPattern(ExchangePattern.InOut);
            e.getIn().setHeader(CxfConstants.OPERATION_NAME, operation);
            e.getIn().setBody(parameters);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "&synchronous=true", "" })
    public void nullParameterWithoutMatchingMethod(String options) {
        Exchange reply = send(options, "noSuchMethod", "123", null);

        NoSuchMethodException e = assertInstanceOf(NoSuchMethodException.class, reply.getException());
        assertEquals("Cannot find method with name: noSuchMethod having parameters assignable from:"
                     + " [class java.lang.String,null]",
                e.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = { "&synchronous=true", "" })
    public void httpErrorIsCxfOperationException(String options) {
        Exchange reply = send(options + "&cookieHandler=#cookies", "fail", "1");

        CxfOperationException e = assertInstanceOf(CxfOperationException.class, reply.getException());
        assertEquals(500, e.getStatusCode());
        assertEquals("failed 1", e.getResponseBody());
        assertEquals("value", e.getResponseHeaders().get("key"));
        List<HttpCookie> stored = cookies.getCookieStore(reply).getCookies();
        assertEquals(1, stored.size(), "cookies: " + stored);
    }

    @ParameterizedTest
    @ValueSource(strings = { "&synchronous=true", "" })
    public void httpErrorOfExchangeWithoutFromEndpoint(String options) {
        String uri = "cxfrs://" + address() + "?httpClientAPI=false&resourceClasses=" + ErrorService.class.getName() + options;
        Exchange exchange = new DefaultExchange(context, ExchangePattern.InOut);
        exchange.getIn().setHeader(CxfConstants.OPERATION_NAME, "fail");
        exchange.getIn().setBody(new Object[] { "1" });

        Exchange reply = template.send(uri, exchange);

        CxfOperationException e = assertInstanceOf(CxfOperationException.class, reply.getException());
        assertEquals(500, e.getStatusCode());
    }

    @ParameterizedTest
    @ValueSource(strings = { "&synchronous=true", "" })
    public void httpErrorWithoutThrowExceptionOnFailure(String options) {
        Exchange reply = send(options + "&throwExceptionOnFailure=false", "fail", "1");

        WebApplicationException e = assertInstanceOf(InternalServerErrorException.class, reply.getException());
        assertEquals(500, e.getResponse().getStatus());
    }

    @ParameterizedTest
    @ValueSource(strings = { "&synchronous=true", "" })
    public void exceptionOfResponseExceptionMapperKeepsItsType(String options) {
        Exchange reply = send(options + "&providers=#customExceptionMapper", "failMapped");

        CustomException e = assertInstanceOf(CustomException.class, reply.getException());
        assertEquals("status 500", e.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = { "&synchronous=true", "" })
    public void connectionErrorKeepsItsType(String options) {
        try (AvailablePortFinder.Port unused = AvailablePortFinder.find()) {
            Exchange reply = sendTo("http://localhost:" + unused.getPort(), options, "fail", "1");

            assertInstanceOf(ProcessingException.class, reply.getException());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "&synchronous=true", "" })
    public void exceptionBeforeTheCallKeepsItsType(String options) {
        // CXF refuses a null path parameter before it sends the request
        Exchange reply = send(options + "&cookieHandler=#cookies", "fail", new Object[] { null });

        assertInstanceOf(IllegalArgumentException.class, reply.getException());
    }

    @ParameterizedTest
    @ValueSource(strings = { "&synchronous=true", "" })
    public void httpErrorBeforeTheCallIsCxfOperationException(String options) {
        Exchange reply = send(options + "&cookieHandler=#cookies", "refuse");

        CxfOperationException e = assertInstanceOf(CxfOperationException.class, reply.getException());
        assertEquals(403, e.getStatusCode());
    }

    @Path("/errors")
    public interface ErrorService {

        @GET
        @Path("/fail/{id}")
        String fail(@PathParam("id") String id);

        @GET
        @Path("/failMapped")
        String failMapped() throws CustomException;

        // not a resource method: the proxy runs it on the client
        default String refuse() {
            throw new ForbiddenException();
        }
    }

    public static class ErrorServiceImpl implements ErrorService {

        @Override
        public String fail(String id) {
            throw new WebApplicationException(
                    Response.status(500).header("key", "value").header("Set-Cookie", "session=abc").entity("failed " + id)
                            .build());
        }

        @Override
        public String failMapped() {
            throw new InternalServerErrorException();
        }
    }

    public static class CustomResponseExceptionMapper implements ResponseExceptionMapper<CustomException> {

        @Override
        public CustomException fromResponse(Response response) {
            return new CustomException("status " + response.getStatus());
        }
    }
}
