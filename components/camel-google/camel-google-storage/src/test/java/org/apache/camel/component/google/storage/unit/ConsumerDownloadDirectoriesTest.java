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
package org.apache.camel.component.google.storage.unit;

import java.nio.file.Path;

import org.apache.camel.EndpointInject;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.google.storage.GoogleCloudStorageConstants;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The consumer creates the directories of the file it downloads an object to.
 */
class ConsumerDownloadDirectoriesTest extends GoogleCloudStorageBaseTest {

    @TempDir
    static Path directory;

    @EndpointInject
    private ProducerTemplate template;

    @EndpointInject("mock:consumed")
    private MockEndpoint consumed;

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:putObject").startupOrder(1)
                        .to("google-storage://myCamelBucket?autoCreateBucket=true");

                from("google-storage://myCamelBucket?autoCreateBucket=true&deleteAfterRead=true&downloadFileName="
                     + directory.resolve("not-there-yet") + "/${file:name}")
                        .startupOrder(2)
                        .to("mock:consumed");
            }
        };
    }

    @Test
    void createsTheDirectoriesOfTheDownloadedFile() throws Exception {
        consumed.expectedMessageCount(2);

        template.sendBodyAndHeader("direct:putObject", "top", GoogleCloudStorageConstants.OBJECT_NAME, "top.txt");
        template.sendBodyAndHeader("direct:putObject", "nested", GoogleCloudStorageConstants.OBJECT_NAME,
                "folder/nested.txt");

        MockEndpoint.assertIsSatisfied(context);
        assertThat(consumed.getExchanges()).allSatisfy(e -> assertThat(e.getException()).isNull());

        Path base = directory.resolve("not-there-yet");
        assertThat(base.resolve("top.txt")).hasContent("top");
        assertThat(base.resolve("folder/nested.txt")).hasContent("nested");
    }
}
