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
package org.apache.camel.component.huaweicloud.dms;

import java.util.List;

import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.huaweicloud.dms.constants.DMSProperties;
import org.apache.camel.component.huaweicloud.dms.models.DmsInstance;
import org.apache.camel.component.huaweicloud.dms.models.ListInstancesRequest;
import org.apache.camel.component.huaweicloud.dms.models.ListInstancesResponse;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The region option is not required, but the client needs the region or the endpoint option. The operation in the URI
 * is not checked against its enums when the endpoint is created, so the exchange property can still choose it.
 */
public class DMSEndpointOptionsTest extends CamelTestSupport {
    TestConfiguration testConfiguration = new TestConfiguration();

    @BindToRegistry("dmsClient")
    DmsClient mockClient = Mockito.mock(DmsClient.class);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:noRegion")
                        .to("hwcloud-dms:listInstances?"
                            + "accessKey=" + testConfiguration.getProperty("accessKey")
                            + "&secretKey=" + testConfiguration.getProperty("secretKey")
                            + "&projectId=" + testConfiguration.getProperty("projectId"));

                from("direct:operationFromProperty")
                        .to("hwcloud-dms:fromProperty?"
                            + "accessKey=" + testConfiguration.getProperty("accessKey")
                            + "&secretKey=" + testConfiguration.getProperty("secretKey")
                            + "&projectId=" + testConfiguration.getProperty("projectId")
                            + "&endpoint=" + testConfiguration.getProperty("endpoint")
                            + "&dmsClient=#dmsClient");
            }
        };
    }

    @Test
    public void testNoRegionAndNoEndpoint() {
        Exception e = assertThrows(Exception.class, () -> template.sendBody("direct:noRegion", null));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertEquals("The region or the endpoint option must be set", cause.getMessage());
    }

    @Test
    public void testOperationFromPropertyWithoutRegion() {
        Mockito.when(mockClient.listInstances(Mockito.any(ListInstancesRequest.class)))
                .thenReturn(new ListInstancesResponse()
                        .withInstances(List.of(new DmsInstance().withName("instance-1")))
                        .withInstanceNum(1));

        String body = template.send("direct:operationFromProperty",
                exchange -> exchange.setProperty(DMSProperties.OPERATION, "listInstances"))
                .getMessage().getBody(String.class);

        assertEquals("instance-1", body.replaceAll(".*\"name\":\"([^\"]+)\".*", "$1"));
    }
}
