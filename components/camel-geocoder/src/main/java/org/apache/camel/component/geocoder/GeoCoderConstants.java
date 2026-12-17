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

import org.apache.camel.spi.Metadata;

public final class GeoCoderConstants {

    /**
     * The address. The producer reads it as the address to look up, which replaces the address of the endpoint (the
     * value when the operation is address), and sets it to the formatted address of the first result. A latitude and
     * longitude, from the endpoint or the CamelGeoCoderLatlng header, takes precedence over it.
     */
    @Metadata(description = "The address. The producer reads it as the address to look up, which replaces the address of"
                            + " the endpoint (the value when the operation is address), and sets it to the formatted address"
                            + " of the first result. A latitude and longitude, from the endpoint or the CamelGeoCoderLatlng"
                            + " header, takes precedence over it.",
              javaType = "String")
    public static final String ADDRESS = "CamelGeoCoderAddress";
    /**
     * The latitude and longitude, separated by a comma. The producer reads it as the location to look up, which
     * replaces the latitude and longitude of the endpoint (the value when the operation is latlng) and takes precedence
     * over an address, and sets it to the location of the first result. For Nominatim, it sets a space after the comma.
     * For the address current, it holds the geolocated location also when the reverse lookup of the address finds
     * nothing (status ZERO_RESULTS).
     */
    @Metadata(description = "The latitude and longitude, separated by a comma. The producer reads it as the location to look"
                            + " up, which replaces the latitude and longitude of the endpoint (the value when the operation is"
                            + " latlng) and takes precedence over an address, and sets it to the location of the first result."
                            + " For Nominatim, it sets a space after the comma. For the address current, it holds the"
                            + " geolocated location also when the reverse lookup of the address finds nothing (status ZERO_RESULTS).",
              javaType = "String")
    public static final String LATLNG = "CamelGeoCoderLatlng";
    /**
     * The latitude of the first result, with 8 decimals.
     */
    @Metadata(description = "The latitude of the first result, with 8 decimals.", javaType = "String")
    public static final String LAT = "CamelGeoCoderLat";
    /**
     * The longitude of the first result, with 8 decimals.
     */
    @Metadata(description = "The longitude of the first result, with 8 decimals.", javaType = "String")
    public static final String LNG = "CamelGeoCoderLng";
    /**
     * The status of the lookup: OK, or ZERO_RESULTS when no place is found. When Google rejects the request, it is
     * REQUEST_DENIED, OVER_QUERY_LIMIT, OVER_DAILY_LIMIT, INVALID_REQUEST or UNKNOWN_ERROR, and for an error answer of
     * Nominatim it is ERROR. The producer sets the other headers only when the status is OK, except that for the
     * address current it sets CamelGeoCoderLatlng to the geolocated location also when the status is ZERO_RESULTS.
     */
    @Metadata(description = "The status of the lookup: OK, or ZERO_RESULTS when no place is found. When Google rejects the"
                            + " request, it is REQUEST_DENIED, OVER_QUERY_LIMIT, OVER_DAILY_LIMIT, INVALID_REQUEST or"
                            + " UNKNOWN_ERROR, and for an error answer of Nominatim it is ERROR. The producer sets the other"
                            + " headers only when the status is OK, except that for the address current it sets"
                            + " CamelGeoCoderLatlng to the geolocated location also when the status is ZERO_RESULTS.",
              javaType = "org.apache.camel.component.geocoder.GeocoderStatus")
    public static final String STATUS = "CamelGeoCoderStatus";
    /**
     * The code of the first-level administrative area, such as a state. With Google, the short name of the
     * administrative_area_level_1 address component, such as CA. With Nominatim, the ISO 3166-2 code (ISO3166-2-lvl4)
     * of the address, which starts with the country code, such as ES-AN.
     */
    @Metadata(description = "The code of the first-level administrative area, such as a state. With Google, the short name"
                            + " of the administrative_area_level_1 address component, such as CA. With Nominatim, the ISO"
                            + " 3166-2 code (ISO3166-2-lvl4) of the address, which starts with the country code, such as"
                            + " ES-AN.",
              javaType = "String")
    public static final String REGION_CODE = "CamelGeoCoderRegionCode";
    /**
     * The name of the first-level administrative area, such as a state. With Google, the long name of the
     * administrative_area_level_1 address component, and with Nominatim the state of the address.
     */
    @Metadata(description = "The name of the first-level administrative area, such as a state. With Google, the long name"
                            + " of the administrative_area_level_1 address component, and with Nominatim the state of the"
                            + " address.",
              javaType = "String")
    public static final String REGION_NAME = "CamelGeoCoderRegionName";
    /**
     * The name of the city. With Google, the long name of the locality address component, and with Nominatim the city
     * of the address.
     */
    @Metadata(description = "The name of the city. With Google, the long name of the locality address component, and with"
                            + " Nominatim the city of the address.",
              javaType = "String")
    public static final String CITY = "CamelGeoCoderCity";
    /**
     * The name of the country, such as France.
     */
    @Metadata(description = "The name of the country, such as France.", javaType = "String")
    public static final String COUNTRY_LONG = "CamelGeoCoderCountryLong";
    /**
     * The two-letter country code (ISO 3166-1 alpha-2) in upper case, such as FR.
     */
    @Metadata(description = "The two-letter country code (ISO 3166-1 alpha-2) in upper case, such as FR.", javaType = "String")
    public static final String COUNTRY_SHORT = "CamelGeoCoderCountryShort";
    /**
     * The postal code.
     */
    @Metadata(description = "The postal code.", javaType = "String")
    public static final String POSTAL_CODE = "CamelGeoCoderPostalCode";

    private GeoCoderConstants() {
    }

}
