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

import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.Option;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.apache.hc.client5.http.auth.AuthScope;
import org.apache.hc.client5.http.auth.UsernamePasswordCredentials;
import org.apache.hc.client5.http.impl.auth.BasicCredentialsProvider;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.support.ClassicRequestBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The GeoCoder producer for Nominatim.
 */
public class GeoCoderNominatimProducer extends DefaultProducer {
    private static final Logger LOG = LoggerFactory.getLogger(GeoCoderNominatimProducer.class);

    private final GeoCoderEndpoint endpoint;
    private CloseableHttpClient httpClient;

    public GeoCoderNominatimProducer(GeoCoderEndpoint endpoint) {
        super(endpoint);
        this.endpoint = endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        // created on start, and not once in the constructor, so the producer works again after a stop and start
        httpClient = createHttpClient();
    }

    @Override
    protected void doStop() throws Exception {
        if (httpClient != null) {
            httpClient.close();
            httpClient = null;
        }
        super.doStop();
    }

    private CloseableHttpClient createHttpClient() {
        HttpClientBuilder builder = HttpClients.custom()
                .setUserAgent(System.getProperty("http.agent", "Apache Camel"));
        if (endpoint.isProxyDefined()) {
            HttpHost proxy = new HttpHost(endpoint.getProxyHost(), endpoint.getProxyPort());
            builder.setProxy(proxy);
            if (endpoint.isProxyAuthDefined()) {
                endpoint.validateProxyAuthMethod();
                BasicCredentialsProvider credentialsProvider = new BasicCredentialsProvider();
                String password = endpoint.getProxyAuthPassword();
                credentialsProvider.setCredentials(new AuthScope(proxy),
                        new UsernamePasswordCredentials(
                                endpoint.getProxyAuthUsername(), password != null ? password.toCharArray() : null));
                builder.setDefaultCredentialsProvider(credentialsProvider);
            }
        }
        return builder.build();
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        // headers take precedence
        String address = exchange.getIn().getHeader(GeoCoderConstants.ADDRESS, String.class);
        if (address == null) {
            address = endpoint.getAddress();
        }

        String latlng = exchange.getIn().getHeader(GeoCoderConstants.LATLNG, String.class);
        if (latlng == null) {
            latlng = endpoint.getLatlng();
        }
        if (latlng == null && address == null) {
            throw new IllegalArgumentException(GeoCoderEndpoint.NO_VALUE_MESSAGE);
        }

        String geocoded = null;

        if (latlng != null) {
            // the latlng header this producer sets has a space after the comma
            String lat = StringHelper.before(latlng, ",").trim();
            String lng = StringHelper.after(latlng, ",").trim();

            LOG.debug("Geocode for lat/lng {}", latlng);
            geocoded = query(lat, lng);
        } else if (address != null) {
            LOG.debug("Geocode for address {}", address);
            geocoded = query(address);
        }

        LOG.debug("Geocode response {}", geocoded);

        extractResult(geocoded, exchange);
    }

    private String query(String dlat, String dlon) throws IOException {

        Map<String, String> params = new HashMap<>();
        params.put("format", "jsonv2");
        params.put("lat", dlat);
        params.put("lon", dlon);
        addLanguage(params);

        return queryForString("reverse", params);
    }

    private String query(String address) throws IOException {
        Map<String, String> params = new HashMap<>();
        params.put("format", "jsonv2");
        params.put("addressdetails", "1");
        params.put("q", address);
        params.put("limit", "1");
        addLanguage(params);

        return queryForString("search", params);
    }

    private void addLanguage(Map<String, String> params) {
        String language = endpoint.getLanguage();
        if (ObjectHelper.isNotEmpty(language)) {
            params.put("accept-language", language);
        }
    }

    private String queryForString(String operation, Map<String, String> params) throws IOException {
        String url = endpoint.getServerUrl();
        if (!url.endsWith("/")) {
            url += "/";
        }
        url += operation;

        final ClassicRequestBuilder builder = ClassicRequestBuilder.get().setUri(url);

        for (Map.Entry<String, String> entry : params.entrySet()) {
            builder.addParameter(entry.getKey(), entry.getValue());
        }

        return httpClient.execute(builder.build(), resp -> EntityUtils.toString(resp.getEntity()));
    }

    protected void extractResult(String place, Exchange exchange) {
        if (!endpoint.isHeadersOnly()) {
            exchange.getIn().setBody(place);
        }

        if (place != null) {
            place = place.trim();
            // search answers an array, of one place as we ask for limit=1, and [] when nothing is found
            if (place.startsWith("[") && place.endsWith("]")) {
                place = place.substring(1, place.length() - 1).trim();
            }
        }
        if (place == null || place.isEmpty()) {
            exchange.getIn().setHeader(GeoCoderConstants.STATUS, GeocoderStatus.ZERO_RESULTS);
            return;
        }

        final Configuration conf = Configuration.defaultConfiguration().addOptions(Option.SUPPRESS_EXCEPTIONS);
        final DocumentContext doc = JsonPath.using(conf).parse(place);

        Object error = doc.read("$['error']");
        if (error instanceof String) {
            // reverse answers {"error":"Unable to geocode"} when there is no place at the latitude and longitude
            exchange.getIn().setHeader(GeoCoderConstants.STATUS, GeocoderStatus.ZERO_RESULTS);
            return;
        } else if (error != null) {
            // an error answer such as {"error":{"code":400,"message":"..."}}
            exchange.getIn().setHeader(GeoCoderConstants.STATUS, GeocoderStatus.ERROR);
            return;
        }
        exchange.getIn().setHeader(GeoCoderConstants.STATUS, GeocoderStatus.OK);

        exchange.getIn().setHeader(GeoCoderConstants.ADDRESS, doc.read("$['display_name']"));

        // just grab the first element and its lat and lon
        setLatLngToExchangeHeader(doc.read("$['lat']"), doc.read("$['lon']"), exchange);

        extractCountry(doc, exchange.getIn());
        extractCity(doc, exchange.getIn());
        extractPostalCode(doc, exchange.getIn());
        extractRegion(doc, exchange.getIn());
    }

    private void setLatLngToExchangeHeader(String resLat, String resLng, Exchange exchange) {
        if (resLat != null && resLng != null) {
            exchange.getIn().setHeader(GeoCoderConstants.LAT, formatLatOrLon(resLat));
            exchange.getIn().setHeader(GeoCoderConstants.LNG, formatLatOrLon(resLng));
            String resLatlng = formatLatOrLon(resLat) + ", " + formatLatOrLon(resLng);
            exchange.getIn().setHeader(GeoCoderConstants.LATLNG, resLatlng);
        }
    }

    private void extractCountry(DocumentContext doc, Message in) {
        String code = doc.read("$['address']['country_code']");
        if (code != null) {
            code = code.toUpperCase();
        }
        in.setHeader(GeoCoderConstants.COUNTRY_SHORT, code);
        in.setHeader(GeoCoderConstants.COUNTRY_LONG, doc.read("$['address']['country']"));
    }

    private void extractCity(DocumentContext doc, Message in) {
        in.setHeader(GeoCoderConstants.CITY, doc.read("$['address']['city']"));
    }

    private void extractPostalCode(DocumentContext doc, Message in) {
        in.setHeader(GeoCoderConstants.POSTAL_CODE, doc.read("$['address']['postcode']"));
    }

    private void extractRegion(DocumentContext doc, Message in) {
        // jsonv2 gives the ISO 3166-2 code of the state (admin level 4), such as ES-AN, which is kept as it is
        in.setHeader(GeoCoderConstants.REGION_CODE, doc.read("$['address']['ISO3166-2-lvl4']"));
        in.setHeader(GeoCoderConstants.REGION_NAME, doc.read("$['address']['state']"));
    }

    private String formatLatOrLon(String value) {
        return String.format(Locale.ENGLISH, "%.8f", Double.parseDouble(value));
    }
}
