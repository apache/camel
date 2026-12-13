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

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.GetObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectResult;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Request;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Result;
import com.aliyun.sdk.service.oss2.models.ObjectSummary;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * The Camel endpoint needs the region option to create its client, also when the endpoint option is set, as the SDK
 * signs each request with the region. An endpoint with a client that is set needs no region. No test sends a request
 * over the network.
 */
class RegionOptionTest extends CamelTestSupport {

    private static final String REGION_MANDATORY
            = "Region is mandatory to create the client, also when the endpoint option is set";

    // an endpoint without a region and without a client, which creates a mocked client, so that no request leaves
    private static final String NO_REGION_URI = "alibaba-oss:no-region";

    // an endpoint with a client that is set and without a region. A pollEnrich starts the scheduler of its consumer
    private static final String CLIENT_URI = "alibaba-oss:bucket?ossClient=#ossClient&startScheduler=false&initialDelay=0";

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // the registry has no client, so that no endpoint of these tests gets one autowired
        OSSEndpoint endpoint
                = new OSSEndpoint(NO_REGION_URI, "no-region", context.getComponent("alibaba-oss", OSSComponent.class)) {
                    @Override
                    OSSClient createClient() {
                        OSSClient client = Mockito.mock(OSSClient.class);
                        Mockito.when(client.listObjectsV2(Mockito.any(ListObjectsV2Request.class)))
                                .thenReturn(Mockito.mock(ListObjectsV2Result.class));
                        return client;
                    }
                };
        context.addEndpoint(NO_REGION_URI, endpoint);
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:pollEnrichWithoutRegion").pollEnrich(NO_REGION_URI, 500);
            }
        };
    }

    @Test
    void createClientWithEndpointAndNoRegionFails() {
        OSSEndpoint endpoint = new OSSEndpoint();
        endpoint.setAccessKey("ak");
        endpoint.setSecretKey("sk");
        endpoint.setEndpoint("https://oss.invalid");

        // a client that the test creates is closed at once, so it sends no request
        Throwable thrown = catchThrowable(() -> OSSUtils.createClient(endpoint).close());

        assertThat(thrown).as("the exception of the creation of a client with the endpoint option and no region")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(REGION_MANDATORY);
    }

    @Test
    void routeThatConsumesWithEndpointAndNoRegionDoesNotStart() {
        // with startScheduler=false no poll runs, and the endpoint option names a host that does not exist
        Throwable thrown = catchThrowable(() -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?endpoint=https://oss.invalid&accessKey=ak&secretKey=sk&startScheduler=false")
                        .routeId("noRegion").to("mock:noRegion");
            }
        }));

        assertThat(thrown).as("the exception of the start of a route that consumes with the endpoint option and no region")
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage(REGION_MANDATORY);
    }

    @Test
    void pollEnrichWithoutRegionFailsTheExchange() {
        Exchange exchange = template.send("direct:pollEnrichWithoutRegion", e -> e.getIn().setBody("in"));

        assertThat(exchange.getException()).as("the exception of a pollEnrich without region and without client")
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage(REGION_MANDATORY);
    }

    @Test
    void endpointWithClientThatIsSetNeedsNoRegion() throws Exception {
        context.getRegistry().bind("ossClient", clientWithOneObject());
        MockEndpoint mock = getMockEndpoint("mock:consumed");
        mock.expectedBodiesReceived("the object");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(CLIENT_URI).routeId("consumer").convertBodyTo(String.class).to("mock:consumed");
                from("direct:pollEnrichWithClient").pollEnrich(CLIENT_URI, 10000).convertBodyTo(String.class);
            }
        });

        // the consumer of the route starts no scheduler, so the test polls itself
        assertThat(((OSSConsumer) context.getRoute("consumer").getConsumer()).poll()).isEqualTo(1);
        mock.assertIsSatisfied();
        assertThat(template.requestBody("direct:pollEnrichWithClient", "in", String.class))
                .as("the body that the pollEnrich returns").isEqualTo("the object");
    }

    /**
     * A client of a bucket with the one object a.txt.
     */
    private static OSSClient clientWithOneObject() {
        ObjectSummary summary = Mockito.mock(ObjectSummary.class);
        Mockito.when(summary.key()).thenReturn("a.txt");
        ListObjectsV2Result listing = Mockito.mock(ListObjectsV2Result.class);
        Mockito.when(listing.contents()).thenReturn(List.of(summary));

        OSSClient client = Mockito.mock(OSSClient.class);
        Mockito.when(client.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenReturn(listing);
        Mockito.when(client.getObject(Mockito.any(GetObjectRequest.class))).thenAnswer(i -> {
            GetObjectResult result = Mockito.mock(GetObjectResult.class);
            Mockito.when(result.body()).thenReturn(new ByteArrayInputStream("the object".getBytes(StandardCharsets.UTF_8)));
            return result;
        });
        return client;
    }
}
