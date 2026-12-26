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
package org.apache.camel.component.google.drive;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class GoogleDriveEndpointServiceUrlTest {

    private static final String URI = "google-drive:drive-files/list?clientId=id&clientSecret=secret";

    @Test
    public void serviceUrlHasTheApiNameAndMethodName() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();
            GoogleDriveEndpoint endpoint = context.getEndpoint(URI, GoogleDriveEndpoint.class);
            assertEquals("drive:DRIVE_FILES:list", endpoint.getServiceUrl());
        }
    }

    @Test
    public void serviceUrlIsNullWithoutTheApiNameOrMethodName() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();
            GoogleDriveEndpoint endpoint = context.getEndpoint(URI, GoogleDriveEndpoint.class);

            endpoint.getConfiguration().setMethodName(null);
            assertNull(endpoint.getServiceUrl());

            endpoint.getConfiguration().setMethodName("list");
            endpoint.getConfiguration().setApiName(null);
            assertNull(endpoint.getServiceUrl());
        }
    }
}
