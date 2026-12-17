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

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An endpoint without a value, such as geocoder:address or geocoder:latlng:, takes the value from the header, and fails
 * clearly when the header is not set either.
 */
public class GeoCoderNoValueTest extends GeoCoderNominatimTestSupport {

    @ParameterizedTest
    @ValueSource(strings = { "direct:nominatimLatlngEmpty", "direct:nominatimLatlng", "direct:nominatimAddress" })
    public void testAddressHeaderIsLookedUp(String route) throws Exception {
        answerFromResource("search", "search-calle-marie-curie.json");

        // an empty latlng of the endpoint (geocoder:latlng:) used to fail with a NullPointerException here
        Exchange result = template.request(route,
                e -> e.getIn().setHeader(GeoCoderConstants.ADDRESS, "Calle Marie Curie, Sevilla"));

        assertThat(result.getException()).isNull();
        assertThat(result.getIn().getHeader(GeoCoderConstants.STATUS)).isEqualTo(GeocoderStatus.OK);
        assertThat(lastQuery("search")).contains("q=Calle");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "direct:nominatimLatlngEmpty", "direct:nominatimLatlng", "direct:nominatimAddress", "direct:nominatimAddressEmpty",
            "direct:google" })
    public void testNoValueAndNoHeaderFails(String route) {
        Exchange result = template.request(route, e -> e.getIn().setBody("Test"));

        assertThat(result.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No address or latitude and longitude to look up");
        // nothing was sent to the server
        assertThat(lastQuery("search")).isNull();
        assertThat(lastQuery("reverse")).isNull();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                String nominatim = "?type=NOMINATIM&serverUrl=RAW(" + serverUrl() + ")";
                from("direct:nominatimLatlngEmpty").to("geocoder:latlng:" + nominatim);
                from("direct:nominatimLatlng").to("geocoder:latlng" + nominatim);
                from("direct:nominatimAddress").to("geocoder:address" + nominatim);
                from("direct:nominatimAddressEmpty").to("geocoder:address:" + nominatim);
                // the check is before any request, so Google needs no real key here
                from("direct:google").to("geocoder:address:?apiKey=AIzaTest");
            }
        };
    }
}
