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
package org.apache.camel.component.geocoder;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.catalog.EndpointValidationResult;
import org.apache.camel.catalog.RuntimeCamelCatalog;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.EndpointUriFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The path of the endpoint is described as the operation (address or latlng) and the value, so that a URI built from
 * the options works, and a URI parsed into options gives the right operation and value.
 */
public class GeoCoderUriRoundTripTest {

    private static final String SERVER = "http://127.0.0.1:0";

    private CamelContext context;
    private RuntimeCamelCatalog catalog;

    @BeforeEach
    public void createContext() {
        context = new DefaultCamelContext();
        context.start();
        catalog = context.getCamelContextExtension().getContextPlugin(RuntimeCamelCatalog.class);
    }

    @AfterEach
    public void stopContext() {
        if (context != null) {
            context.stop();
        }
    }

    @Test
    public void testBuildAddressUriFromOptions() throws Exception {
        String uri = factory().buildUri("geocoder", options("address", "Paris"), false);

        assertThat(uri).startsWith("geocoder:address:Paris?");
        GeoCoderEndpoint endpoint = context.getEndpoint(uri, GeoCoderEndpoint.class);
        assertThat(endpoint.getOperation()).isEqualTo("address");
        assertThat(endpoint.getAddress()).isEqualTo("Paris");
        assertThat(endpoint.getLatlng()).isNull();
    }

    @Test
    public void testBuildLatlngUriFromOptions() throws Exception {
        String uri = factory().buildUri("geocoder", options("latlng", "48.8566,2.3522"), false);

        assertThat(uri).startsWith("geocoder:latlng:48.8566,2.3522?");
        GeoCoderEndpoint endpoint = context.getEndpoint(uri, GeoCoderEndpoint.class);
        assertThat(endpoint.getOperation()).isEqualTo("latlng");
        assertThat(endpoint.getLatlng()).isEqualTo("48.8566,2.3522");
        assertThat(endpoint.getAddress()).isNull();
    }

    @Test
    public void testParseAddressUriIntoOptions() throws Exception {
        Map<String, String> properties = catalog.endpointProperties("geocoder:address:Paris?type=NOMINATIM");

        assertThat(properties).containsEntry("operation", "address").containsEntry("value", "Paris")
                .containsEntry("type", "NOMINATIM");
    }

    @Test
    public void testParseLatlngUriIntoOptions() throws Exception {
        Map<String, String> properties = catalog.endpointProperties("geocoder:latlng:52.52,13.405?type=NOMINATIM");

        assertThat(properties).containsEntry("operation", "latlng").containsEntry("value", "52.52,13.405");
    }

    @Test
    public void testParsedOptionsBuildTheSameEndpoint() throws Exception {
        Map<String, String> properties
                = catalog.endpointProperties("geocoder:address:Paris?type=NOMINATIM&serverUrl=" + SERVER);

        String uri = catalog.asEndpointUri("geocoder", properties, false);

        GeoCoderEndpoint endpoint = context.getEndpoint(uri, GeoCoderEndpoint.class);
        assertThat(endpoint.getAddress()).isEqualTo("Paris");
        assertThat(endpoint.getType()).isEqualTo(GeoCoderType.NOMINATIM);
    }

    @Test
    public void testAddressWithColon() throws Exception {
        String uri = "geocoder:address:Unit 5: Main Street?type=NOMINATIM&serverUrl=" + SERVER;

        // the value is all of the path after the operation, also when it contains a colon
        assertThat(context.getEndpoint(uri, GeoCoderEndpoint.class).getAddress()).isEqualTo("Unit 5: Main Street");
        assertThat(catalog.endpointProperties(uri)).containsEntry("operation", "address")
                .containsEntry("value", "Unit 5: Main Street");
    }

    @Test
    public void testUnknownOperationIsInvalidInTheCatalog() {
        EndpointValidationResult result = catalog.validateProperties("geocoder", Map.of("operation", "street"));

        assertThat(result.getInvalidEnum()).containsEntry("operation", "street");
    }

    @Test
    public void testOperationAndValueAreRequiredInTheCatalog() {
        EndpointValidationResult result = catalog.validateProperties("geocoder", Map.of("type", "NOMINATIM"));

        assertThat(result.getRequired()).contains("operation", "value");
    }

    private EndpointUriFactory factory() {
        return context.getCamelContextExtension().getEndpointUriFactory("geocoder");
    }

    private static Map<String, Object> options(String operation, String value) {
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("operation", operation);
        options.put("value", value);
        options.put("type", "NOMINATIM");
        options.put("serverUrl", SERVER);
        return options;
    }
}
