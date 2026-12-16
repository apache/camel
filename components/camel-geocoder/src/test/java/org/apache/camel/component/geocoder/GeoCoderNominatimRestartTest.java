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

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Nominatim producer closes its HTTP client when it stops, and must create a new one when the same producer starts
 * again, as the Service contract allows. A route restart does not show this, as it creates a new producer.
 */
public class GeoCoderNominatimRestartTest extends GeoCoderNominatimTestSupport {

    @Test
    public void testLookupAfterProducerRestart() throws Exception {
        answerFromResource("reverse", "reverse-sevilla.json");

        Endpoint endpoint = context.getEndpoint(
                "geocoder:latlng:37.38619,-5.99255?type=NOMINATIM&serverUrl=RAW(" + serverUrl() + ")");
        Producer producer = endpoint.createProducer();
        try {
            producer.start();
            assertThat(lookup(producer).getIn().getHeader(GeoCoderConstants.STATUS)).isEqualTo(GeocoderStatus.OK);

            producer.stop();
            producer.start();

            Exchange result = lookup(producer);
            assertThat(result.getException()).isNull();
            assertThat(result.getIn().getHeader(GeoCoderConstants.STATUS)).isEqualTo(GeocoderStatus.OK);
            assertThat(result.getIn().getHeader(GeoCoderConstants.CITY)).isEqualTo("Sevilla");
        } finally {
            producer.stop();
        }
    }

    private Exchange lookup(Producer producer) {
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody("Test");
        try {
            producer.process(exchange);
        } catch (Exception e) {
            exchange.setException(e);
        }
        return exchange;
    }
}
