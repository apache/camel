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
package org.apache.camel.oaipmh;

import java.util.List;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.oaipmh.component.model.OAIPMHConstants;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that verify the correct OAI-PMH arguments are sent for each verb, including verb set by header and
 * resumptionToken handling.
 */
class OAIPMHVerbArgumentMatrixTest extends CamelTestSupport {

    private static final String OAI_PATH = "/oai/request";

    private static final String GET_RECORD_RESPONSE = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                                                      + "<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\">\n"
                                                      + "  <responseDate>2020-01-01T00:00:00Z</responseDate>\n"
                                                      + "  <request verb=\"GetRecord\">http://localhost/oai/request</request>\n"
                                                      + "  <GetRecord>\n"
                                                      + "    <record>\n"
                                                      + "      <header><identifier>oai:test:1</identifier><datestamp>2020-01-01</datestamp></header>\n"
                                                      + "      <metadata/>\n"
                                                      + "    </record>\n"
                                                      + "  </GetRecord>\n"
                                                      + "</OAI-PMH>";

    private static final String LIST_IDENTIFIERS_RESPONSE
            = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
              + "<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\">\n"
              + "  <responseDate>2020-01-01T00:00:00Z</responseDate>\n"
              + "  <request verb=\"ListIdentifiers\" metadataPrefix=\"oai_dc\">http://localhost/oai/request</request>\n"
              + "  <ListIdentifiers>\n"
              + "    <header><identifier>oai:test:1</identifier><datestamp>2020-01-01</datestamp></header>\n"
              + "  </ListIdentifiers>\n"
              + "</OAI-PMH>";

    private static final String IDENTIFY_RESPONSE = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                                                    + "<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\">\n"
                                                    + "  <responseDate>2020-01-01T00:00:00Z</responseDate>\n"
                                                    + "  <request verb=\"Identify\">http://localhost/oai/request</request>\n"
                                                    + "  <Identify>\n"
                                                    + "    <repositoryName>Test</repositoryName>\n"
                                                    + "    <baseURL>http://localhost/oai/request</baseURL>\n"
                                                    + "    <protocolVersion>2.0</protocolVersion>\n"
                                                    + "    <earliestDatestamp>2000-01-01</earliestDatestamp>\n"
                                                    + "    <deletedRecord>no</deletedRecord>\n"
                                                    + "    <granularity>YYYY-MM-DD</granularity>\n"
                                                    + "    <adminEmail>admin@test</adminEmail>\n"
                                                    + "  </Identify>\n"
                                                    + "</OAI-PMH>";

    private static final String LIST_METADATA_FORMATS_RESPONSE
            = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
              + "<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\">\n"
              + "  <responseDate>2020-01-01T00:00:00Z</responseDate>\n"
              + "  <request verb=\"ListMetadataFormats\">http://localhost/oai/request</request>\n"
              + "  <ListMetadataFormats>\n"
              + "    <metadataFormat>\n"
              + "      <metadataPrefix>oai_dc</metadataPrefix>\n"
              + "      <schema>http://www.openarchives.org/OAI/2.0/oai_dc.xsd</schema>\n"
              + "      <metadataNamespace>http://www.openarchives.org/OAI/2.0/oai_dc/</metadataNamespace>\n"
              + "    </metadataFormat>\n"
              + "  </ListMetadataFormats>\n"
              + "</OAI-PMH>";

    private static final String LIST_SETS_RESPONSE = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                                                     + "<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\">\n"
                                                     + "  <responseDate>2020-01-01T00:00:00Z</responseDate>\n"
                                                     + "  <request verb=\"ListSets\">http://localhost/oai/request</request>\n"
                                                     + "  <ListSets>\n"
                                                     + "    <set><setSpec>music</setSpec><setName>Music</setName></set>\n"
                                                     + "  </ListSets>\n"
                                                     + "</OAI-PMH>";

    private static final String LIST_IDENTIFIERS_PAGE1_RESPONSE
            = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
              + "<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\">\n"
              + "  <responseDate>2020-01-01T00:00:00Z</responseDate>\n"
              + "  <request verb=\"ListIdentifiers\" metadataPrefix=\"oai_dc\">http://localhost/oai/request</request>\n"
              + "  <ListIdentifiers>\n"
              + "    <header><identifier>oai:test:1</identifier><datestamp>2020-01-01</datestamp></header>\n"
              + "    <resumptionToken completeListSize=\"2\" cursor=\"0\">token123</resumptionToken>\n"
              + "  </ListIdentifiers>\n"
              + "</OAI-PMH>";

    private static final String LIST_IDENTIFIERS_PAGE2_RESPONSE
            = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
              + "<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\">\n"
              + "  <responseDate>2020-01-01T00:00:00Z</responseDate>\n"
              + "  <request verb=\"ListIdentifiers\" resumptionToken=\"token123\">http://localhost/oai/request</request>\n"
              + "  <ListIdentifiers>\n"
              + "    <header><identifier>oai:test:2</identifier><datestamp>2020-01-01</datestamp></header>\n"
              + "    <resumptionToken completeListSize=\"2\" cursor=\"1\"/>\n"
              + "  </ListIdentifiers>\n"
              + "</OAI-PMH>";

    private static WireMockServer wireMockServer;
    private static int port;

    @BeforeAll
    static void startServer() {
        // Use dynamicPort() so WireMock binds the OS-assigned port atomically — no race between
        // AvailablePortFinder.find() and wireMockServer.start() on a loaded CI machine.
        wireMockServer = new WireMockServer(wireMockConfig().dynamicPort());
        wireMockServer.start();
        port = wireMockServer.port();
    }

    @AfterAll
    static void stopServer() {
        if (wireMockServer != null) {
            wireMockServer.stop();
        }
    }

    @BeforeEach
    void resetWireMock() {
        wireMockServer.resetAll();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:getrecord")
                        .to("oaipmh://localhost:" + port + OAI_PATH
                            + "?verb=GetRecord&identifier=oai:test:1&metadataPrefix=oai_dc");

                from("direct:identify")
                        .to("oaipmh://localhost:" + port + OAI_PATH + "?verb=Identify");

                from("direct:listmetadataformats-with-id")
                        .to("oaipmh://localhost:" + port + OAI_PATH
                            + "?verb=ListMetadataFormats&identifier=oai:test:1");

                from("direct:listmetadataformats-without-id")
                        .to("oaipmh://localhost:" + port + OAI_PATH
                            + "?verb=ListMetadataFormats");

                from("direct:listidentifiers")
                        .to("oaipmh://localhost:" + port + OAI_PATH
                            + "?verb=ListIdentifiers&metadataPrefix=oai_dc&from=2020-01-01&until=2020-12-31&set=music");

                from("direct:listsets")
                        .to("oaipmh://localhost:" + port + OAI_PATH + "?verb=ListSets");

                from("direct:verbbyheader")
                        .to("oaipmh://localhost:" + port + OAI_PATH
                            + "?verb=ListRecords&metadataPrefix=oai_dc&identifier=oai:test:1");

                from("direct:resumptiontoken")
                        .to("oaipmh://localhost:" + port + OAI_PATH
                            + "?verb=ListIdentifiers&metadataPrefix=oai_dc&from=2020-01-01&until=2020-12-31&set=music");
            }
        };
    }

    @Test
    void getRecordSendsOnlyVerbMetadataPrefixAndIdentifier() {
        wireMockServer.stubFor(any(urlPathEqualTo(OAI_PATH))
                .willReturn(aResponse().withStatus(200).withBody(GET_RECORD_RESPONSE)));

        template.requestBody("direct:getrecord", null, List.class);

        wireMockServer.verify(getRequestedFor(urlPathEqualTo(OAI_PATH))
                .withQueryParam("verb", equalTo("GetRecord"))
                .withQueryParam("metadataPrefix", equalTo("oai_dc"))
                .withQueryParam("identifier", equalTo("oai:test:1"))
                .withoutQueryParam("from")
                .withoutQueryParam("until")
                .withoutQueryParam("set"));
    }

    @Test
    void identifySendsOnlyVerb() {
        wireMockServer.stubFor(any(urlPathEqualTo(OAI_PATH))
                .willReturn(aResponse().withStatus(200).withBody(IDENTIFY_RESPONSE)));

        template.requestBody("direct:identify", null, List.class);

        wireMockServer.verify(getRequestedFor(urlPathEqualTo(OAI_PATH))
                .withQueryParam("verb", equalTo("Identify"))
                .withoutQueryParam("metadataPrefix")
                .withoutQueryParam("identifier")
                .withoutQueryParam("from")
                .withoutQueryParam("until")
                .withoutQueryParam("set"));
    }

    @Test
    void listMetadataFormatsSendsVerbAndIdentifier() {
        wireMockServer.stubFor(any(urlPathEqualTo(OAI_PATH))
                .willReturn(aResponse().withStatus(200).withBody(LIST_METADATA_FORMATS_RESPONSE)));

        template.requestBody("direct:listmetadataformats-with-id", null, List.class);

        wireMockServer.verify(getRequestedFor(urlPathEqualTo(OAI_PATH))
                .withQueryParam("verb", equalTo("ListMetadataFormats"))
                .withQueryParam("identifier", equalTo("oai:test:1"))
                .withoutQueryParam("metadataPrefix")
                .withoutQueryParam("from")
                .withoutQueryParam("until")
                .withoutQueryParam("set"));
    }

    @Test
    void listMetadataFormatsWithoutIdentifier() {
        wireMockServer.stubFor(any(urlPathEqualTo(OAI_PATH))
                .willReturn(aResponse().withStatus(200).withBody(LIST_METADATA_FORMATS_RESPONSE)));

        template.requestBody("direct:listmetadataformats-without-id", null, List.class);

        wireMockServer.verify(getRequestedFor(urlPathEqualTo(OAI_PATH))
                .withQueryParam("verb", equalTo("ListMetadataFormats"))
                .withoutQueryParam("metadataPrefix")
                .withoutQueryParam("identifier")
                .withoutQueryParam("from")
                .withoutQueryParam("until")
                .withoutQueryParam("set"));
    }

    @Test
    void listIdentifiersSendsVerbMetadataPrefixFromUntilSet() {
        wireMockServer.stubFor(any(urlPathEqualTo(OAI_PATH))
                .willReturn(aResponse().withStatus(200).withBody(LIST_IDENTIFIERS_RESPONSE)));

        template.requestBody("direct:listidentifiers", null, List.class);

        wireMockServer.verify(getRequestedFor(urlPathEqualTo(OAI_PATH))
                .withQueryParam("verb", equalTo("ListIdentifiers"))
                .withQueryParam("metadataPrefix", equalTo("oai_dc"))
                .withQueryParam("from", equalTo("2020-01-01"))
                .withQueryParam("until", equalTo("2020-12-31"))
                .withQueryParam("set", equalTo("music"))
                .withoutQueryParam("identifier"));
    }

    @Test
    void listSetsSendsOnlyVerb() {
        wireMockServer.stubFor(any(urlPathEqualTo(OAI_PATH))
                .willReturn(aResponse().withStatus(200).withBody(LIST_SETS_RESPONSE)));

        template.requestBody("direct:listsets", null, List.class);

        wireMockServer.verify(getRequestedFor(urlPathEqualTo(OAI_PATH))
                .withQueryParam("verb", equalTo("ListSets"))
                .withoutQueryParam("metadataPrefix")
                .withoutQueryParam("identifier")
                .withoutQueryParam("from")
                .withoutQueryParam("until")
                .withoutQueryParam("set"));
    }

    @Test
    void verbSetByHeaderOverridesEndpointVerb() {
        wireMockServer.stubFor(any(urlPathEqualTo(OAI_PATH))
                .willReturn(aResponse().withStatus(200).withBody(IDENTIFY_RESPONSE)));

        // Endpoint has verb=ListRecords, but the header overrides to Identify
        template.requestBodyAndHeader("direct:verbbyheader", null,
                OAIPMHConstants.VERB, "Identify", List.class);

        // Should have sent Identify (no metadataPrefix, identifier, etc.)
        wireMockServer.verify(getRequestedFor(urlPathEqualTo(OAI_PATH))
                .withQueryParam("verb", equalTo("Identify"))
                .withoutQueryParam("metadataPrefix")
                .withoutQueryParam("identifier")
                .withoutQueryParam("from")
                .withoutQueryParam("until")
                .withoutQueryParam("set"));
    }

    @Test
    void resumptionTokenRequestSendsOnlyVerbAndToken() {
        // Use Scenario to serve different responses for page 1 and page 2
        wireMockServer.stubFor(any(urlPathEqualTo(OAI_PATH))
                .inScenario("pagination")
                .whenScenarioStateIs("Started")
                .willReturn(aResponse().withStatus(200).withBody(LIST_IDENTIFIERS_PAGE1_RESPONSE))
                .willSetStateTo("page2"));

        wireMockServer.stubFor(any(urlPathEqualTo(OAI_PATH))
                .inScenario("pagination")
                .whenScenarioStateIs("page2")
                .willReturn(aResponse().withStatus(200).withBody(LIST_IDENTIFIERS_PAGE2_RESPONSE)));

        List<?> result = template.requestBody("direct:resumptiontoken", null, List.class);
        assertNotNull(result);
        assertEquals(2, result.size(), "Should have 2 pages");

        // Verify: 2 requests made
        var requests = wireMockServer.findAll(getRequestedFor(urlPathEqualTo(OAI_PATH)));
        assertEquals(2, requests.size(), "Should have made 2 requests");

        // First request: has metadataPrefix, from, until, set, no resumptionToken
        var firstReq = requests.get(0);
        assertTrue(firstReq.queryParameter("metadataPrefix").isPresent());
        assertTrue(firstReq.queryParameter("from").isPresent());
        assertTrue(firstReq.queryParameter("until").isPresent());
        assertTrue(firstReq.queryParameter("set").isPresent());
        assertTrue(!firstReq.queryParameter("resumptionToken").isPresent());

        // Second request: only verb + resumptionToken, no other params
        var secondReq = requests.get(1);
        assertEquals("ListIdentifiers", secondReq.queryParameter("verb").firstValue());
        assertEquals("token123", secondReq.queryParameter("resumptionToken").firstValue());
        assertTrue(!secondReq.queryParameter("metadataPrefix").isPresent());
        assertTrue(!secondReq.queryParameter("from").isPresent());
        assertTrue(!secondReq.queryParameter("until").isPresent());
        assertTrue(!secondReq.queryParameter("set").isPresent());
    }

    @Test
    void fromAndUntilSetByHeaders() {
        wireMockServer.stubFor(any(urlPathEqualTo(OAI_PATH))
                .willReturn(aResponse().withStatus(200).withBody(LIST_IDENTIFIERS_RESPONSE)));

        String uri = "oaipmh://localhost:" + port + OAI_PATH
                     + "?verb=ListIdentifiers&metadataPrefix=oai_dc";

        template.requestBodyAndHeaders(uri, null,
                java.util.Map.of(
                        OAIPMHConstants.FROM, "2021-06-01",
                        OAIPMHConstants.UNTIL, "2021-12-31",
                        OAIPMHConstants.SET, "physics"),
                List.class);

        wireMockServer.verify(getRequestedFor(urlPathEqualTo(OAI_PATH))
                .withQueryParam("verb", equalTo("ListIdentifiers"))
                .withQueryParam("metadataPrefix", equalTo("oai_dc"))
                .withQueryParam("from", equalTo("2021-06-01"))
                .withQueryParam("until", equalTo("2021-12-31"))
                .withQueryParam("set", equalTo("physics")));
    }
}
