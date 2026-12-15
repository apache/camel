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
package org.apache.camel.telemetry.decorators;

import java.net.SocketTimeoutException;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.HttpResponseAware;
import org.apache.camel.telemetry.SpanDecorator;
import org.apache.camel.telemetry.TagConstants;
import org.apache.camel.telemetry.mock.MockSpanAdapter;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class AbstractSpanDecoratorTest {

    private static final String TEST_URI = "test:/uri?query=hello";

    @Test
    public void testGetOperationName() {
        Endpoint endpoint = Mockito.mock(Endpoint.class);

        Mockito.when(endpoint.getEndpointUri()).thenReturn(TEST_URI);

        SpanDecorator decorator = new AbstractSpanDecorator() {
            @Override
            public String getComponent() {
                return null;
            }

            @Override
            public String getComponentClassName() {
                return null;
            }
        };

        // Operation name is scheme, as no specific span decorator to
        // identify an appropriate name
        assertEquals("test", decorator.getOperationName(null, endpoint));
    }

    @Test
    public void testPre() {
        Endpoint endpoint = Mockito.mock(Endpoint.class);
        Exchange exchange = Mockito.mock(Exchange.class);

        Mockito.when(endpoint.getEndpointUri()).thenReturn(TEST_URI);
        Mockito.when(endpoint.toString()).thenReturn(TEST_URI);
        Mockito.when(exchange.getFromRouteId()).thenReturn("myRouteId");

        SpanDecorator decorator = new AbstractSpanDecorator() {
            @Override
            public String getComponent() {
                return null;
            }

            @Override
            public String getComponentClassName() {
                return null;
            }
        };

        MockSpanAdapter span = new MockSpanAdapter();

        decorator.beforeTracingEvent(span, exchange, endpoint);

        assertEquals("camel-test", span.tags().get(TagConstants.COMPONENT));
        assertEquals("test", span.tags().get(TagConstants.URL_SCHEME));
        assertEquals("uri", span.tags().get(TagConstants.URL_PATH));
        assertEquals("query=hello", span.tags().get(TagConstants.URL_QUERY));
        assertEquals("myRouteId", span.tags().get(TagConstants.ROUTE_ID));
    }

    @Test
    public void testPreUrlPathWithoutUserInfo() {
        Endpoint endpoint = Mockito.mock(Endpoint.class);
        Exchange exchange = Mockito.mock(Exchange.class);

        Mockito.when(endpoint.getEndpointUri()).thenReturn("ftp://scott:tiger@localhost:2121/inbox?binary=true");
        Mockito.when(endpoint.toString()).thenReturn("ftp://scott:xxxxxx@localhost:2121/inbox?binary=true");

        SpanDecorator decorator = new AbstractSpanDecorator() {
            @Override
            public String getComponent() {
                return null;
            }

            @Override
            public String getComponentClassName() {
                return null;
            }
        };

        MockSpanAdapter span = new MockSpanAdapter();

        decorator.beforeTracingEvent(span, exchange, endpoint);

        assertEquals("localhost:2121/inbox", span.tags().get(TagConstants.URL_PATH));
        assertEquals("binary=true", span.tags().get(TagConstants.URL_QUERY));
    }

    @Test
    public void testPreServerAddressPresentedLikeCamelUri() {
        Endpoint endpoint = Mockito.mock(Endpoint.class, Mockito.withSettings().extraInterfaces(EndpointServiceLocation.class));
        Exchange exchange = Mockito.mock(Exchange.class);

        Mockito.when(endpoint.getEndpointUri()).thenReturn("amqp:queue:foo");
        Mockito.when(((EndpointServiceLocation) endpoint).getServiceUrl()).thenReturn("amqp://scott:tiger@localhost:5672");

        SpanDecorator decorator = new AbstractSpanDecorator() {
            @Override
            public String getComponent() {
                return null;
            }

            @Override
            public String getComponentClassName() {
                return null;
            }
        };

        MockSpanAdapter span = new MockSpanAdapter();

        decorator.beforeTracingEvent(span, exchange, endpoint);

        assertEquals("amqp://scott:xxxxxx@localhost:5672", span.tags().get(TagConstants.SERVER_ADDRESS));
    }

    @Test
    public void testPostExchangeFailed() {
        Exchange exchange = Mockito.mock(Exchange.class);

        Mockito.when(exchange.isFailed()).thenReturn(true);

        Exception e = new Exception("Test Message");
        Mockito.when(exchange.getException()).thenReturn(e);

        SpanDecorator decorator = new AbstractSpanDecorator() {
            @Override
            public String getComponent() {
                return null;
            }

            @Override
            public String getComponentClassName() {
                return null;
            }
        };

        MockSpanAdapter span = new MockSpanAdapter();

        decorator.afterTracingEvent(span, exchange);

        assertEquals("true", span.tags().get(TagConstants.ERROR));
        assertEquals(1, span.logEntries().size());
        assertEquals("error", span.logEntries().get(0).fields().get("event"));
        assertEquals("Exception", span.logEntries().get(0).fields().get("error.kind"));
        assertEquals(e.getMessage(), span.logEntries().get(0).fields().get("message"));
        assertEquals("java.lang.Exception", span.tags().get(TagConstants.ERROR_TYPE));
        assertEquals("java.lang.Exception", span.logEntries().get(0).fields().get(TagConstants.EXCEPTION_TYPE));
        assertEquals(e.getMessage(), span.logEntries().get(0).fields().get(TagConstants.EXCEPTION_MESSAGE));
    }

    @Test
    public void testPostExchangeFailedWithHttpStatus() {
        Exchange exchange = Mockito.mock(Exchange.class);
        Mockito.when(exchange.isFailed()).thenReturn(true);

        Exception e = Mockito.mock(Exception.class, Mockito.withSettings().extraInterfaces(HttpResponseAware.class));
        Mockito.when(((HttpResponseAware) e).getHttpResponseCode()).thenReturn(503);
        Mockito.when(exchange.getException()).thenReturn(e);

        SpanDecorator decorator = new AbstractSpanDecorator() {
            @Override
            public String getComponent() {
                return null;
            }

            @Override
            public String getComponentClassName() {
                return null;
            }
        };

        MockSpanAdapter span = new MockSpanAdapter();
        decorator.afterTracingEvent(span, exchange);

        assertEquals("true", span.tags().get(TagConstants.ERROR));
        // HTTP errors use the status code as error type (OpenTelemetry semantic convention)
        assertEquals("503", span.tags().get(TagConstants.ERROR_TYPE));
    }

    @Test
    public void testPostExchangeFailedWrapped() {
        Exchange exchange = Mockito.mock(Exchange.class);
        Mockito.when(exchange.isFailed()).thenReturn(true);
        Mockito.when(exchange.getException())
                .thenReturn(new RuntimeCamelException(new SocketTimeoutException("Read timed out")));

        SpanDecorator decorator = new AbstractSpanDecorator() {
            @Override
            public String getComponent() {
                return null;
            }

            @Override
            public String getComponentClassName() {
                return null;
            }
        };

        MockSpanAdapter span = new MockSpanAdapter();
        decorator.afterTracingEvent(span, exchange);

        // the Camel wrapper exception is removed
        assertEquals("java.net.SocketTimeoutException", span.tags().get(TagConstants.ERROR_TYPE));
        assertEquals("java.net.SocketTimeoutException",
                span.logEntries().get(0).fields().get(TagConstants.EXCEPTION_TYPE));
        assertEquals("Read timed out", span.logEntries().get(0).fields().get(TagConstants.EXCEPTION_MESSAGE));
    }

    @Test
    public void testPostExchangeNotFailed() {
        Exchange exchange = Mockito.mock(Exchange.class);
        Mockito.when(exchange.isFailed()).thenReturn(false);

        SpanDecorator decorator = new AbstractSpanDecorator() {
            @Override
            public String getComponent() {
                return null;
            }

            @Override
            public String getComponentClassName() {
                return null;
            }
        };

        MockSpanAdapter span = new MockSpanAdapter();
        decorator.afterTracingEvent(span, exchange);

        assertNull(span.tags().get(TagConstants.ERROR_TYPE));
        assertEquals(0, span.logEntries().size());
    }

    @Test
    public void testStripSchemeNoOptions() {
        Endpoint endpoint = Mockito.mock(Endpoint.class);

        Mockito.when(endpoint.getEndpointUri()).thenReturn("direct:hello");

        assertEquals("hello", ProcessorSpanDecorator.stripSchemeAndOptions(endpoint));
    }

    @Test
    public void testStripSchemeNoOptionsWithSlashes() {
        Endpoint endpoint = Mockito.mock(Endpoint.class);

        Mockito.when(endpoint.getEndpointUri()).thenReturn("direct://hello");

        assertEquals("hello", ProcessorSpanDecorator.stripSchemeAndOptions(endpoint));
    }

    @Test
    public void testStripSchemeAndOptions() {
        Endpoint endpoint = Mockito.mock(Endpoint.class);

        Mockito.when(endpoint.getEndpointUri()).thenReturn("direct:hello?world=true");

        assertEquals("hello", ProcessorSpanDecorator.stripSchemeAndOptions(endpoint));
    }

}
