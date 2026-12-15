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
package org.apache.camel.component.weather;

import org.apache.camel.spi.Metadata;

/**
 * The Weather constants
 */
public final class WeatherConstants {

    /**
     * The location to query, in the format of the location option, which this header replaces for the producer. The
     * producer ignores it when lat and lon, zip or ids are set, and current or an empty value looks up the location.
     */
    @Metadata(label = "producer", description = "The location to query, in the format of the location option, which this header"
                                                + " replaces for the producer. The producer ignores it when lat and lon, zip or"
                                                + " ids are set, and current or an empty value looks up the location.",
              javaType = "String")
    public static final String WEATHER_LOCATION = "CamelWeatherLocation";
    /**
     * The URL of the request that the consumer or the producer sent to OpenWeatherMap, with its query parameters. The
     * value of the APPID parameter is masked as xxxxxx.
     */
    @Metadata(description = "The URL of the request that the consumer or the producer sent to OpenWeatherMap,"
                            + " with its query parameters. The value of the APPID parameter is masked as xxxxxx.",
              javaType = "String")
    public static final String WEATHER_QUERY = "CamelWeatherQuery";

    private WeatherConstants() {
    }

}
