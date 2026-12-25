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
package org.apache.camel.component.huaweicloud.obs;

import com.obs.services.ObsClient;
import com.obs.services.model.CreateBucketRequest;
import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.huaweicloud.obs.constants.OBSProperties;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Any region ID is accepted: the region option gives the endpoint obs.&lt;region&gt;.myhuaweicloud.com, and the bucket
 * location of createBucket and of the bucket that putObject creates is left to OBS to check.
 */
public class OBSRegionEndpointTest extends CamelTestSupport {

    @BindToRegistry("obsClient")
    ObsClient mockClient = Mockito.mock(ObsClient.class);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:create_bucket")
                        .to("hwcloud-obs:createBucket?accessKey=ak&secretKey=sk&region=cn-north-4"
                            + "&bucketName=my-bucket&bucketLocation=cn-north-4&obsClient=#obsClient");
                from("direct:put_object")
                        .setProperty(OBSProperties.BUCKET_LOCATION, constant("cn-north-4"))
                        .to("hwcloud-obs:putObject?accessKey=ak&secretKey=sk&region=cn-north-4"
                            + "&bucketName=my-bucket&objectName=my-object&obsClient=#obsClient");
            }
        };
    }

    @Test
    public void regionGivesTheEndpointOfAnyRegion() {
        OBSEndpoint endpoint = context.getEndpoint(
                "hwcloud-obs:listBuckets?accessKey=ak&secretKey=sk&region=cn-north-4", OBSEndpoint.class);
        assertEquals("obs.cn-north-4.myhuaweicloud.com", endpoint.buildObsConfiguration().getEndPoint());
    }

    @Test
    public void invalidRegionFails() {
        OBSEndpoint endpoint = context.getEndpoint(
                "hwcloud-obs:listBuckets?accessKey=ak&secretKey=sk&region=cn.north-4", OBSEndpoint.class);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, endpoint::buildObsConfiguration);
        assertEquals("Unexpected regionId: cn.north-4", e.getMessage());
    }

    @Test
    public void createBucketAcceptsAnyBucketLocation() {
        template.sendBody("direct:create_bucket", null);

        ArgumentCaptor<CreateBucketRequest> request = ArgumentCaptor.forClass(CreateBucketRequest.class);
        Mockito.verify(mockClient).createBucket(request.capture());
        assertEquals("my-bucket", request.getValue().getBucketName());
        assertEquals("cn-north-4", request.getValue().getLocation());
    }

    @Test
    public void putObjectCreatesTheBucketInAnyLocation() {
        // the bucket does not exist (headBucket returns false), so putObject creates it first
        template.sendBody("direct:put_object", "content");

        ArgumentCaptor<CreateBucketRequest> request = ArgumentCaptor.forClass(CreateBucketRequest.class);
        Mockito.verify(mockClient).createBucket(request.capture());
        assertEquals("my-bucket", request.getValue().getBucketName());
        assertEquals("cn-north-4", request.getValue().getLocation());
    }
}
