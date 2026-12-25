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
package org.apache.camel.component.google.sheets.stream;

import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class GoogleSheetsStreamEndpointServiceUrlTest {

    @Test
    public void serviceUrlContainsSpreadsheetId() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            GoogleSheetsStreamEndpoint endpoint = context.getEndpoint(
                    "google-sheets-stream:mySpreadsheetId?clientId=id&clientSecret=secret",
                    GoogleSheetsStreamEndpoint.class);
            assertEquals("sheets-stream:mySpreadsheetId", endpoint.getServiceUrl());
            GoogleSheetsStreamEndpoint endpointWithApplicationName = context.getEndpoint(
                    "google-sheets-stream:mySpreadsheetId?clientId=id&clientSecret=secret&applicationName=my-app",
                    GoogleSheetsStreamEndpoint.class);
            assertEquals("sheets-stream:mySpreadsheetId", endpointWithApplicationName.getServiceUrl());
        }
    }

    @Test
    public void serviceUrlIsNullWithoutSpreadsheetId() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            GoogleSheetsStreamEndpoint endpoint = context.getEndpoint(
                    "google-sheets-stream:mySpreadsheetId?clientId=id&clientSecret=secret",
                    GoogleSheetsStreamEndpoint.class);
            endpoint.getConfiguration().setSpreadsheetId(null);
            assertNull(endpoint.getServiceUrl());
        }
    }
}
