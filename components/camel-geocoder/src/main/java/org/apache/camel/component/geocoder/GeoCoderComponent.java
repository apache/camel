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

import java.util.Map;

import com.google.maps.GeoApiContext;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;

/**
 * Represents the component that manages {@link GeoCoderEndpoint}.
 */
@Component("geocoder")
public class GeoCoderComponent extends DefaultComponent {

    @Metadata(label = "advanced",
              description = "To use a custom com.google.maps.GeoApiContext for the requests to Google. When it is set, the"
                            + " apiKey, clientId, clientKey and proxy options of the endpoints are not used.")
    private GeoApiContext geoApiContext;

    public GeoCoderComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        GeoCoderEndpoint endpoint = new GeoCoderEndpoint(uri, this);

        // the path is the operation (address or latlng), a colon, and the value, which is all the rest and may itself
        // contain colons. The value is optional, as the header can give it: a URI built from the options without a
        // value has no colon after the operation, such as geocoder:address
        String operation = remaining.contains(":") ? StringHelper.before(remaining, ":") : remaining;
        if (!GeoCoderEndpoint.OPERATION_ADDRESS.equals(operation) && !GeoCoderEndpoint.OPERATION_LATLNG.equals(operation)) {
            throw new IllegalArgumentException(
                    "The operation (the first part of the path) must be address or latlng, such as geocoder:address:Paris"
                                               + " or geocoder:latlng:48.8566,2.3522, was: " + remaining);
        }
        endpoint.setOperation(operation);
        // an empty value (geocoder:address:) is the same as no value (geocoder:address): the header gives the value
        String value = StringHelper.after(remaining, ":");
        endpoint.setValue(ObjectHelper.isEmpty(value) ? null : value);

        setProperties(endpoint, parameters);
        return endpoint;
    }

    public GeoApiContext getGeoApiContext() {
        return geoApiContext;
    }

    /**
     * To use a custom com.google.maps.GeoApiContext for the requests to Google. When it is set, the apiKey, clientId,
     * clientKey and proxy options of the endpoints are not used.
     */
    public void setGeoApiContext(GeoApiContext geoApiContext) {
        this.geoApiContext = geoApiContext;
    }
}
