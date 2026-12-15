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
package org.apache.camel.component.odata;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests that OData response headers (nextLink, count, ETag) do not persist across pagination requests when reusing the
 * same exchange. This prevents pagination loops from never terminating when a later page doesn't have a nextLink, and
 * prevents stale ETags from being sent on subsequent conditional requests.
 */
public class ODataPaginationHeaderPersistenceTest extends CamelTestSupport {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private ODataEndpoint endpoint;
    private Producer producer;

    @BeforeEach
    public void setUpProducer() throws Exception {
        String uri = "odata:http://localhost:" + wireMock.getPort() + "/odata/Products";
        endpoint = context.getEndpoint(uri, ODataEndpoint.class);
        producer = endpoint.createProducer();
        producer.start();
    }

    @AfterEach
    public void tearDownProducer() throws Exception {
        if (producer != null) {
            producer.stop();
        }
    }

    @Test
    void testNextLinkDoesNotPersistAcrossPaginationRequests() throws Exception {
        // Page 1: has nextLink
        wireMock.stubFor(get(urlPathEqualTo("/odata/Products"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "value": [{"ID": 1, "Name": "Product 1"}],
                                  "@odata.nextLink": "http://localhost/odata/Products?$skip=1"
                                }
                                """)));

        Exchange exchange = endpoint.createExchange();
        producer.process(exchange);

        assertEquals(200, exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        assertEquals("http://localhost/odata/Products?$skip=1",
                exchange.getMessage().getHeader(ODataConstants.NEXT_LINK));

        // Page 2: no nextLink (last page)
        wireMock.stubFor(get(urlPathEqualTo("/odata/Products"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "value": [{"ID": 2, "Name": "Product 2"}]
                                }
                                """)));

        // Reuse the same exchange (simulating pagination loop)
        producer.process(exchange);

        assertEquals(200, exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        // The nextLink from page 1 should NOT persist
        assertNull(exchange.getMessage().getHeader(ODataConstants.NEXT_LINK),
                "nextLink from previous page should not persist when absent in current response");
    }

    @Test
    void testCountDoesNotPersistAcrossPaginationRequests() throws Exception {
        // Page 1: has count
        wireMock.stubFor(get(urlPathEqualTo("/odata/Products"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "value": [{"ID": 1}],
                                  "@odata.count": 100,
                                  "@odata.nextLink": "http://localhost/odata/Products?$skip=1"
                                }
                                """)));

        Exchange exchange = endpoint.createExchange();
        producer.process(exchange);

        assertEquals(200, exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        assertEquals(100L, exchange.getMessage().getHeader(ODataConstants.COUNT));

        // Page 2: no count (OData servers typically only include count on first page)
        wireMock.stubFor(get(urlPathEqualTo("/odata/Products"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "value": [{"ID": 2}]
                                }
                                """)));

        // Reuse the same exchange
        producer.process(exchange);

        assertEquals(200, exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        // The count from page 1 should NOT persist
        assertNull(exchange.getMessage().getHeader(ODataConstants.COUNT),
                "count from previous page should not persist when absent in current response");
    }

    @Test
    void testETagIsRemovedAfterConversionToIfMatch() throws Exception {
        // First request: set an ETag that will be sent as If-Match
        wireMock.stubFor(get(urlPathEqualTo("/odata/Products(1)"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "ID": 1,
                                  "Name": "Product 1",
                                  "@odata.etag": "W/\\"version-1\\""
                                }
                                """)));

        Exchange exchange = endpoint.createExchange();
        exchange.getMessage().setHeader(ODataConstants.OPERATION, ODataOperation.READ_ENTRY);
        exchange.getMessage().setHeader(ODataConstants.KEY, "1");

        producer.process(exchange);

        assertEquals(200, exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        assertEquals("W/\"version-1\"", exchange.getMessage().getHeader(ODataConstants.ETAG));

        // Second request: use the ETag from first response as If-Match condition
        wireMock.stubFor(get(urlPathEqualTo("/odata/Products(1)"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        // This response has no ETag
                        .withBody("""
                                {
                                  "ID": 1,
                                  "Name": "Product 1 Updated"
                                }
                                """)));

        // The incoming ETag should be removed after being moved to If-Match
        producer.process(exchange);

        // Verify the second request carried If-Match: W/"version-1"
        wireMock.verify(getRequestedFor(urlPathEqualTo("/odata/Products(1)"))
                .withHeader("If-Match", equalTo("W/\"version-1\"")));

        assertEquals(200, exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        // No ETag in response, so header should be absent (not contain the stale value from the first response)
        assertNull(exchange.getMessage().getHeader(ODataConstants.ETAG),
                "ETag should be absent when response has no ETag");
    }

    @Test
    void testETagClearedAfter204WithoutETag() throws Exception {
        // First: a GET that returns an ETag
        wireMock.stubFor(get(urlPathEqualTo("/odata/Products(1)"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "ID": 1,
                                  "Name": "Product 1",
                                  "@odata.etag": "W/\\"version-1\\""
                                }
                                """)));

        Exchange exchange = endpoint.createExchange();
        exchange.getMessage().setHeader(ODataConstants.OPERATION, ODataOperation.READ_ENTRY);
        exchange.getMessage().setHeader(ODataConstants.KEY, "1");

        producer.process(exchange);

        assertEquals("W/\"version-1\"", exchange.getMessage().getHeader(ODataConstants.ETAG));

        // Second: a PATCH that returns 204 (no body, no ETag header)
        wireMock.stubFor(patch(urlPathEqualTo("/odata/Products(1)"))
                .willReturn(aResponse()
                        .withStatus(204)));

        exchange.getMessage().setHeader(ODataConstants.OPERATION, ODataOperation.UPDATE);
        exchange.getMessage().setBody("{\"Name\": \"Product 1 Updated\"}");

        producer.process(exchange);

        // Verify the PATCH was sent with If-Match (ETag moved to If-Match before the request)
        wireMock.verify(patchRequestedFor(urlPathEqualTo("/odata/Products(1)"))
                .withHeader("If-Match", equalTo("W/\"version-1\"")));

        assertEquals(204, exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        // 204 without ETag response header: stale ETag from the GET must not persist
        assertNull(exchange.getMessage().getHeader(ODataConstants.ETAG),
                "ETag should not persist on a 204 response without an ETag header");
    }

    @Test
    void testAllODataHeadersClearedWhenAbsentInResponse() throws Exception {
        // Page 1: has all OData headers
        wireMock.stubFor(get(urlPathEqualTo("/odata/Products"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("ETag", "W/\"collection-v1\"")
                        .withBody("""
                                {
                                  "value": [{"ID": 1}],
                                  "@odata.count": 50,
                                  "@odata.nextLink": "http://localhost/odata/Products?$skip=1"
                                }
                                """)));

        Exchange exchange = endpoint.createExchange();
        // Disable gzip compression to get predictable ETag value
        exchange.getMessage().setHeader("Accept-Encoding", "identity");
        producer.process(exchange);

        assertEquals(200, exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        assertEquals(50L, exchange.getMessage().getHeader(ODataConstants.COUNT));
        assertEquals("http://localhost/odata/Products?$skip=1",
                exchange.getMessage().getHeader(ODataConstants.NEXT_LINK));
        assertEquals("W/\"collection-v1\"", exchange.getMessage().getHeader(ODataConstants.ETAG));

        // Page 2: none of the OData headers
        wireMock.stubFor(get(urlPathEqualTo("/odata/Products"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "value": [{"ID": 2}]
                                }
                                """)));

        // Reuse the same exchange
        producer.process(exchange);

        assertEquals(200, exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        // All OData response headers from page 1 should be cleared
        assertNull(exchange.getMessage().getHeader(ODataConstants.COUNT),
                "count should be cleared when absent in response");
        assertNull(exchange.getMessage().getHeader(ODataConstants.NEXT_LINK),
                "nextLink should be cleared when absent in response");
        assertNull(exchange.getMessage().getHeader(ODataConstants.ETAG),
                "ETag should be cleared when absent in response");
    }

    @Test
    void testHeadersUpdatedCorrectlyWhenPresentInBothResponses() throws Exception {
        // Page 1: has count and nextLink with specific values
        wireMock.stubFor(get(urlPathEqualTo("/odata/Products"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "value": [{"ID": 1}],
                                  "@odata.count": 100,
                                  "@odata.nextLink": "http://localhost/odata/Products?$skip=1"
                                }
                                """)));

        Exchange exchange = endpoint.createExchange();
        producer.process(exchange);

        assertEquals(100L, exchange.getMessage().getHeader(ODataConstants.COUNT));
        assertEquals("http://localhost/odata/Products?$skip=1",
                exchange.getMessage().getHeader(ODataConstants.NEXT_LINK));

        // Page 2: has DIFFERENT count and nextLink values
        wireMock.stubFor(get(urlPathEqualTo("/odata/Products"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "value": [{"ID": 2}],
                                  "@odata.count": 200,
                                  "@odata.nextLink": "http://localhost/odata/Products?$skip=2"
                                }
                                """)));

        producer.process(exchange);

        // Values should be updated to the new page's values
        assertEquals(200L, exchange.getMessage().getHeader(ODataConstants.COUNT),
                "count should be updated to new value from current response");
        assertEquals("http://localhost/odata/Products?$skip=2",
                exchange.getMessage().getHeader(ODataConstants.NEXT_LINK),
                "nextLink should be updated to new value from current response");
    }
}
