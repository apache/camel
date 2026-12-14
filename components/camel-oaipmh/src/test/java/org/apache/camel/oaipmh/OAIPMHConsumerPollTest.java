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

import java.util.concurrent.TimeUnit;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

/**
 * Tests that the OAI-PMH consumer correctly resets the harvester after completing a full pagination pass, so that the
 * next poll cycle starts a fresh harvest from page 1 instead of continuing with a stale resumption token.
 *
 * <p>
 * The consumer's {@code poll()} calls {@code asynHarvest()} once per cycle (fetching one page), then resets the
 * harvester when the last page is reached ({@code isEmpty() == true}). With a two-page response the sequence is:
 * <ol>
 * <li>Poll 1 → page 1 (resumptionToken stored)</li>
 * <li>Poll 2 → page 2 (token exhausted, harvester reset)</li>
 * <li>Poll 3 → page 1 again (proves reset)</li>
 * <li>Poll 4 → page 2 again</li>
 * </ol>
 * Receiving 4 messages proves the harvester was properly reset between the two full passes.
 */
class OAIPMHConsumerPollTest extends CamelTestSupport {

    private static final String OAI_PATH = "/oai/request";

    // Page 1: contains a resumptionToken so the harvester knows there is more data
    private static final String LIST_RECORDS_PAGE1 = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                                                     + "<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\">\n"
                                                     + "  <responseDate>2020-01-01T00:00:00Z</responseDate>\n"
                                                     + "  <request verb=\"ListRecords\" metadataPrefix=\"oai_dc\">http://localhost/oai/request</request>\n"
                                                     + "  <ListRecords>\n"
                                                     + "    <record>\n"
                                                     + "      <header><identifier>oai:test:1</identifier><datestamp>2020-01-01</datestamp></header>\n"
                                                     + "      <metadata/>\n"
                                                     + "    </record>\n"
                                                     + "    <resumptionToken completeListSize=\"2\" cursor=\"0\">token123</resumptionToken>\n"
                                                     + "  </ListRecords>\n"
                                                     + "</OAI-PMH>";

    // Page 2: empty resumptionToken signals the end of the list
    private static final String LIST_RECORDS_PAGE2 = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                                                     + "<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\">\n"
                                                     + "  <responseDate>2020-01-01T00:00:00Z</responseDate>\n"
                                                     + "  <request verb=\"ListRecords\" resumptionToken=\"token123\">http://localhost/oai/request</request>\n"
                                                     + "  <ListRecords>\n"
                                                     + "    <record>\n"
                                                     + "      <header><identifier>oai:test:2</identifier><datestamp>2020-01-02</datestamp></header>\n"
                                                     + "      <metadata/>\n"
                                                     + "    </record>\n"
                                                     + "    <resumptionToken completeListSize=\"2\" cursor=\"1\"/>\n"
                                                     + "  </ListRecords>\n"
                                                     + "</OAI-PMH>";

    private static WireMockServer wireMockServer;
    private static int port;

    @BeforeAll
    static void startServer() {
        AvailablePortFinder.Port reserved = AvailablePortFinder.find();
        port = reserved.getPort();
        reserved.close();
        wireMockServer = new WireMockServer(wireMockConfig().port(port));
        wireMockServer.start();
    }

    @AfterAll
    static void stopServer() {
        if (wireMockServer != null) {
            wireMockServer.stop();
        }
    }

    @BeforeEach
    void setupStubs() {
        // Register WireMock stubs BEFORE the first poll fires. The route uses initialDelay=2000
        // (2 seconds) to ensure the stubs registered here are visible when the consumer first polls.
        // CamelTestSupport's setUp() (a @BeforeEach in the superclass) starts the Camel context
        // before this method runs; with initialDelay=2000 the first poll fires well after this
        // @BeforeEach completes.
        wireMockServer.stubFor(any(urlPathEqualTo(OAI_PATH))
                .inScenario("poll-reset")
                .whenScenarioStateIs("Started")
                .willReturn(aResponse().withStatus(200).withBody(LIST_RECORDS_PAGE1))
                .willSetStateTo("page2"));

        wireMockServer.stubFor(any(urlPathEqualTo(OAI_PATH))
                .inScenario("poll-reset")
                .whenScenarioStateIs("page2")
                .willReturn(aResponse().withStatus(200).withBody(LIST_RECORDS_PAGE2))
                .willSetStateTo("cycle2page1"));

        wireMockServer.stubFor(any(urlPathEqualTo(OAI_PATH))
                .inScenario("poll-reset")
                .whenScenarioStateIs("cycle2page1")
                .willReturn(aResponse().withStatus(200).withBody(LIST_RECORDS_PAGE1))
                .willSetStateTo("cycle2page2"));

        wireMockServer.stubFor(any(urlPathEqualTo(OAI_PATH))
                .inScenario("poll-reset")
                .whenScenarioStateIs("cycle2page2")
                .willReturn(aResponse().withStatus(200).withBody(LIST_RECORDS_PAGE2)));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        /*
         * Use a short delay (500 ms) so that the consumer polls rapidly enough for the test to complete
         * within the assertion timeout.  Each poll fetches exactly one page via asynHarvest().
         */
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("oaipmh://localhost:" + port + OAI_PATH
                     + "?verb=ListRecords&metadataPrefix=oai_dc&delay=500&initialDelay=2000")
                        .to("mock:result");
            }
        };
    }

    /**
     * Verifies that the consumer resets the harvester after a full pagination pass. A WireMock scenario serves page 1
     * and page 2 in a cycle that repeats, so we expect 4 messages total (2 pages × 2 full passes).
     */
    @Test
    void harvesterResetsAfterFullPass() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        // 2 pages per pass × 2 full passes = 4 messages
        mock.expectedMessageCount(4);

        MockEndpoint.assertIsSatisfied(context, 30, TimeUnit.SECONDS);
    }
}
