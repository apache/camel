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
import org.apache.camel.component.huaweicloud.common.models.ServiceKeys;
import org.apache.camel.component.huaweicloud.dms.constants.DMSProperties;
import org.apache.camel.component.huaweicloud.dms.models.CreateInstanceRequest;
import org.apache.camel.component.huaweicloud.dms.models.CreateInstanceResponse;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The availability zones of createInstance, from the option and from the CamelHwCloudDmsAvailableZones exchange
 * property as text or as a list, and text exchange properties that are not a String.
 */
public class CreateInstanceAvailableZonesTest extends CamelTestSupport {
    TestConfiguration testConfiguration = new TestConfiguration();

    @BindToRegistry("dmsClient")
    DmsClient mockClient = Mockito.mock(DmsClient.class);

    @BindToRegistry("serviceKeys")
    ServiceKeys serviceKeys = new ServiceKeys(
            testConfiguration.getProperty("accessKey"),
            testConfiguration.getProperty("secretKey"));

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:operation")
                        .to("hwcloud-dms:createInstance?"
                            + "serviceKeys=#serviceKeys"
                            + "&projectId=" + testConfiguration.getProperty("projectId")
                            + "&region=" + testConfiguration.getProperty("region")
                            + "&dmsClient=#dmsClient"
                            + "&name=" + testConfiguration.getProperty("name")
                            + "&engine=kafka"
                            + "&engineVersion=" + testConfiguration.getProperty("engineVersion")
                            + "&specification=" + testConfiguration.getProperty("specification")
                            + "&storageSpace=1000"
                            + "&partitionNum=500"
                            + "&vpcId=" + testConfiguration.getProperty("vpcId")
                            + "&securityGroupId=" + testConfiguration.getProperty("securityGroupId")
                            + "&subnetId=" + testConfiguration.getProperty("subnetId")
                            + "&availableZones=RAW(az1, az2)"
                            + "&productId=" + testConfiguration.getProperty("productId")
                            + "&kafkaManagerUser=" + testConfiguration.getProperty("kafkaManagerUser")
                            + "&kafkaManagerPassword=" + testConfiguration.getProperty("kafkaManagerPassword")
                            + "&storageSpecCode=" + testConfiguration.getProperty("storageSpecCode"));
            }
        };
    }

    @BeforeEach
    void mockResponse() {
        Mockito.when(mockClient.createInstance(Mockito.any(CreateInstanceRequest.class)))
                .thenReturn(new CreateInstanceResponse().withInstanceId("test-instance-id"));
    }

    @Test
    public void testZonesFromOptionAreTrimmed() {
        template.sendBody("direct:operation", null);

        assertEquals(List.of("az1", "az2"), sentZones());
    }

    @Test
    public void testZonesFromPropertyAsText() {
        template.send("direct:operation",
                exchange -> exchange.setProperty(DMSProperties.AVAILABLE_ZONES, " az3 ,az4,"));

        assertEquals(List.of("az3", "az4"), sentZones());
    }

    @Test
    public void testZonesFromPropertyAsList() {
        template.send("direct:operation",
                exchange -> exchange.setProperty(DMSProperties.AVAILABLE_ZONES, List.of("az5", "az6")));

        assertEquals(List.of("az5", "az6"), sentZones());
    }

    @Test
    public void testTextPropertyThatIsNotAString() {
        template.send("direct:operation",
                exchange -> exchange.setProperty(DMSProperties.NAME, new StringBuilder("name-from-property")));

        assertEquals("name-from-property", sentRequest().getBody().getName());
    }

    private List<String> sentZones() {
        return sentRequest().getBody().getAvailableZones();
    }

    private CreateInstanceRequest sentRequest() {
        ArgumentCaptor<CreateInstanceRequest> request = ArgumentCaptor.forClass(CreateInstanceRequest.class);
        Mockito.verify(mockClient).createInstance(request.capture());
        return request.getValue();
    }
}
