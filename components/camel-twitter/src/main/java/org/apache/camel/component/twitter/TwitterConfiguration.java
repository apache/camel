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
package org.apache.camel.component.twitter;

import org.apache.camel.component.twitter.data.EndpointType;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.util.ObjectHelper;
import twitter4j.Twitter;

@UriParams
@Deprecated(since = "4.25")
public class TwitterConfiguration {

    @UriParam(label = "consumer", defaultValue = "polling", enums = "polling,direct",
              description = "How the consumer reads. With polling, each poll of the scheduler (see delay) reads the"
                            + " tweets or direct messages (sinceId and filterOld say which ones). With direct, the consumer"
                            + " also reads once when it starts, without a since id, and the scheduler then polls as well,"
                            + " starting after the newest id of that first read instead of sinceId (twitter-search and"
                            + " twitter-directmessage only when filterOld is on). The producer does not use it.")
    private EndpointType type = EndpointType.POLLING;
    @UriParam(label = "security", security = "secret",
              description = "The OAuth access token of the Twitter account that the "
                            + "endpoint acts as. It overrides the accessToken of the component. The four "
                            + "consumerKey, consumerSecret, accessToken and accessTokenSecret options are "
                            + "required.")
    private String accessToken;
    @UriParam(label = "security", security = "secret",
              description = "The OAuth access token secret that goes with accessToken. It "
                            + "overrides the accessTokenSecret of the component.")
    private String accessTokenSecret;
    @UriParam(label = "security", security = "secret",
              description = "The OAuth consumer key (API key) of the Twitter app. It "
                            + "overrides the consumerKey of the component. The four consumerKey, "
                            + "consumerSecret, accessToken and accessTokenSecret options are required.")
    private String consumerKey;
    @UriParam(label = "security", security = "secret",
              description = "The OAuth consumer secret (API key secret) of the Twitter "
                            + "app. It overrides the consumerSecret of the component.")
    private String consumerSecret;
    @UriParam(label = "consumer,filter",
              description = "Not used: no twitter-directmessage, twitter-search or "
                            + "twitter-timeline endpoint reads this option.")
    private String userIds;
    @UriParam(label = "consumer,filter", defaultValue = "true",
              description = "Whether to skip what an earlier poll already returned, by "
                            + "keeping the highest id seen (in memory only, starting from sinceId). A "
                            + "twitter-search consumer sends that id as the since id of the search, so each poll "
                            + "returns newer tweets only; without it each poll repeats the whole search. A "
                            + "twitter-directmessage consumer drops the direct messages up to that id. It has "
                            + "no effect on a twitter-timeline consumer, which always polls with the since id "
                            + "of the newest tweet seen, nor on the twitter-search producer, which always sends "
                            + "the sinceId option.")
    private boolean filterOld = true;
    @UriParam(label = "consumer,filter", defaultValue = "1",
              description = "The id to start after: only tweets or direct messages with a "
                            + "greater id are read (the since_id of the Twitter API), for example to resume "
                            + "after a restart. A polling consumer starts from it and then moves on to the "
                            + "newest id it receives: twitter-search sends it as the since id when filterOld is "
                            + "on, twitter-timeline sends it when it is 1 or more, and "
                            + "twitter-directmessage drops the direct messages up to it when filterOld is on "
                            + "and it is above 1. The twitter-search producer sends it with every search unless "
                            + "the CamelTwitterSinceId header is set. A direct consumer does not use it.")
    private long sinceId = 1;
    @UriParam(label = "consumer,filter",
              description = "Restricts the search to tweets in this language, given as an "
                            + "ISO 639-1 code such as en (the lang of the Twitter search). Only twitter-search "
                            + "uses it; the CamelTwitterSearchLanguage header overrides it for the producer.")
    private String lang;
    @UriParam(label = "consumer,filter", defaultValue = "5",
              description = "The number of results to request per call (the count of the "
                            + "Twitter API): the tweets per page of a twitter-search search, the tweets per "
                            + "poll of a twitter-timeline polling consumer, and the direct messages per request "
                            + "of a twitter-directmessage consumer. It must be 1 or more. The CamelTwitterCount "
                            + "header overrides it for the twitter-search producer.")
    private Integer count = 5;
    @UriParam(label = "consumer,filter", defaultValue = "1",
              description = "For twitter-search, the number of pages of results to read "
                            + "per poll or per producer call: each further page is one more search request, and "
                            + "the reading stops early when there is no next page. A twitter-timeline polling "
                            + "consumer sends it as the page of the timeline request, so it selects which page "
                            + "to read, not how many. The CamelTwitterNumberOfPages header overrides it for the "
                            + "twitter-search producer. twitter-directmessage does not use it.")
    private Integer numberOfPages = 1;
    @UriParam(label = "consumer,sort", defaultValue = "true",
              description = "Whether a consumer sorts the tweets of each poll by id, so "
                            + "the oldest is routed first. It sorts the tweets of twitter-search and "
                            + "twitter-timeline consumers; the direct messages of twitter-directmessage keep "
                            + "the order of the Twitter API, newest first. The twitter-search producer does not "
                            + "sort its list.")
    private boolean sortById = true;
    @UriParam(label = "proxy",
              description = "The host name of an HTTP proxy to call the Twitter API "
                            + "through. When set, httpProxyPort must be set too. It overrides the httpProxyHost "
                            + "of the component.")
    private String httpProxyHost;
    @UriParam(label = "proxy",
              description = "The user name to authenticate on the HTTP proxy with, "
                            + "together with httpProxyPassword. It overrides the httpProxyUser of the "
                            + "component.")
    private String httpProxyUser;
    @UriParam(label = "proxy", security = "secret",
              description = "The password of httpProxyUser on the HTTP proxy. It "
                            + "overrides the httpProxyPassword of the component.")
    private String httpProxyPassword;
    @UriParam(label = "proxy",
              description = "The port of the HTTP proxy, required when httpProxyHost is "
                            + "set. It overrides the httpProxyPort of the component.")
    private Integer httpProxyPort;
    @UriParam(label = "consumer,advanced",
              description = "Not used: no twitter-directmessage, twitter-search or "
                            + "twitter-timeline endpoint reads this option.")
    private String locations;
    @UriParam(label = "consumer,advanced",
              description = "The latitude, in decimal degrees, of the center of the area "
                            + "of a geographic search. A twitter-search consumer sends the geocode of the "
                            + "search only when latitude, longitude and radius are all set. The twitter-search "
                            + "producer and the other schemes do not use it.")
    private Double latitude;
    @UriParam(label = "consumer,advanced",
              description = "The longitude, in decimal degrees, of the center of the area "
                            + "of a geographic search. A twitter-search consumer sends the geocode of the "
                            + "search only when latitude, longitude and radius are all set. The twitter-search "
                            + "producer and the other schemes do not use it.")
    private Double longitude;
    @UriParam(label = "consumer,advanced",
              description = "The radius, in the unit of distanceMetric, of the area of a "
                            + "geographic search around latitude and longitude. A twitter-search consumer sends "
                            + "the geocode of the search only when latitude, longitude and radius are all set. "
                            + "The twitter-search producer and the other schemes do not use it.")
    private Double radius;
    @UriParam(label = "consumer,advanced", defaultValue = "km", enums = "km,mi",
              description = "The unit of radius in a geographic search: km for kilometers "
                            + "or mi for miles. Another value fails the creation of the endpoint.")
    private String distanceMetric = "km";
    @UriParam(label = "consumer,advanced", defaultValue = "true",
              description = "Whether every Twitter API call of the endpoint asks for the "
                            + "extended mode of tweets (tweet_mode=extended), so that getText() of a tweet "
                            + "returns its full text, also beyond 140 characters, instead of a truncated text.")
    private boolean extendedMode = true;

    /**
     * Singleton, on demand instances of Twitter4J's Twitter. This should not be created by an endpoint's doStart(),
     * etc., since instances of twitter can be supplied by the route itself.
     */
    private Twitter twitter;

    /**
     * Ensures required fields are available.
     */
    public void checkComplete() {
        if (twitter == null
                && (ObjectHelper.isEmpty(consumerKey) || ObjectHelper.isEmpty(consumerSecret)
                        || ObjectHelper.isEmpty(accessToken) || ObjectHelper.isEmpty(accessTokenSecret))) {
            throw new IllegalArgumentException(
                    "twitter or all of consumerKey, consumerSecret, accessToken, and accessTokenSecret must be set!");
        }
        if (twitter == null && ObjectHelper.isNotEmpty(httpProxyHost)) {
            // Twitter4J opens the proxy connection with these values only on the first call to the Twitter API
            if (httpProxyPort == null) {
                throw new IllegalArgumentException(
                        "httpProxyPort must be set when httpProxyHost is set (httpProxyHost=" + httpProxyHost + ")");
            }
            if (ObjectHelper.isNotEmpty(httpProxyUser) && httpProxyPassword == null) {
                throw new IllegalArgumentException(
                        "httpProxyPassword must be set when httpProxyUser is set (httpProxyUser=" + httpProxyUser + ")");
            }
        }
        if (distanceMetric != null && !"km".equals(distanceMetric) && !"mi".equals(distanceMetric)) {
            throw new IllegalArgumentException(
                    "distanceMetric must be km or mi, was: " + distanceMetric);
        }
    }

    /**
     * Builds {@link Twitter} with the current configuration.
     */
    protected Twitter buildTwitter() {
        checkComplete();

        Twitter.TwitterBuilder builder = Twitter.newBuilder()
                .oAuthConsumer(consumerKey, consumerSecret)
                .oAuthAccessToken(accessToken, accessTokenSecret)
                .tweetModeExtended(isExtendedMode())
                .httpProxyHost(getHttpProxyHost())
                .httpProxyUser(getHttpProxyUser())
                .httpProxyPassword(getHttpProxyPassword());

        if (getHttpProxyPort() != null) {
            builder.httpProxyPort(getHttpProxyPort());
        }

        return builder.build();
    }

    public Twitter getTwitter() {
        if (twitter == null) {
            twitter = buildTwitter();
        }
        return twitter;
    }

    public void setTwitter(Twitter twitter) {
        this.twitter = twitter;
    }

    public String getConsumerKey() {
        return consumerKey;
    }

    /**
     * The OAuth consumer key (API key) of the Twitter app. It overrides the consumerKey of the component. The four
     * consumerKey, consumerSecret, accessToken and accessTokenSecret options are required.
     */
    public void setConsumerKey(String consumerKey) {
        this.consumerKey = consumerKey;
    }

    public String getConsumerSecret() {
        return consumerSecret;
    }

    /**
     * The OAuth consumer secret (API key secret) of the Twitter app. It overrides the consumerSecret of the component.
     */
    public void setConsumerSecret(String consumerSecret) {
        this.consumerSecret = consumerSecret;
    }

    public String getAccessToken() {
        return accessToken;
    }

    /**
     * The OAuth access token of the Twitter account that the endpoint acts as. It overrides the accessToken of the
     * component. The four consumerKey, consumerSecret, accessToken and accessTokenSecret options are required.
     */
    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    public String getAccessTokenSecret() {
        return accessTokenSecret;
    }

    /**
     * The OAuth access token secret that goes with accessToken. It overrides the accessTokenSecret of the component.
     */
    public void setAccessTokenSecret(String accessTokenSecret) {
        this.accessTokenSecret = accessTokenSecret;
    }

    public EndpointType getType() {
        return type;
    }

    /**
     * How the consumer reads. With polling, each poll of the scheduler (see delay) reads the tweets or direct messages
     * (sinceId and filterOld say which ones). With direct, the consumer also reads once when it starts, without a since
     * id, and the scheduler then polls as well, starting after the newest id of that first read instead of sinceId
     * (twitter-search and twitter-directmessage only when filterOld is on). The producer does not use it.
     */
    public void setType(EndpointType type) {
        this.type = type;
    }

    public String getLocations() {
        return locations;
    }

    /**
     * Not used: no twitter-directmessage, twitter-search or twitter-timeline endpoint reads this option.
     */
    public void setLocations(String locations) {
        this.locations = locations;
    }

    public String getUserIds() {
        return userIds;
    }

    /**
     * Not used: no twitter-directmessage, twitter-search or twitter-timeline endpoint reads this option.
     */
    public void setUserIds(String userIds) {
        this.userIds = userIds;
    }

    public boolean isFilterOld() {
        return filterOld;
    }

    /**
     * Whether to skip what an earlier poll already returned, by keeping the highest id seen (in memory only, starting
     * from sinceId). A twitter-search consumer sends that id as the since id of the search, so each poll returns newer
     * tweets only; without it each poll repeats the whole search. A twitter-directmessage consumer drops the direct
     * messages up to that id. It has no effect on a twitter-timeline consumer, which always polls with the since id of
     * the newest tweet seen, nor on the twitter-search producer, which always sends the sinceId option.
     */
    public void setFilterOld(boolean filterOld) {
        this.filterOld = filterOld;
    }

    public long getSinceId() {
        return sinceId;
    }

    /**
     * The id to start after: only tweets or direct messages with a greater id are read (the since_id of the Twitter
     * API), for example to resume after a restart. A polling consumer starts from it and then moves on to the newest id
     * it receives: twitter-search sends it as the since id when filterOld is on, twitter-timeline sends it when it is 1
     * or more, and twitter-directmessage drops the direct messages up to it when filterOld is on and it is above 1. The
     * twitter-search producer sends it with every search unless the CamelTwitterSinceId header is set. A direct
     * consumer does not use it.
     */
    public void setSinceId(long sinceId) {
        this.sinceId = sinceId;
    }

    public String getLang() {
        return lang;
    }

    /**
     * Restricts the search to tweets in this language, given as an ISO 639-1 code such as en (the lang of the Twitter
     * search). Only twitter-search uses it; the CamelTwitterSearchLanguage header overrides it for the producer.
     */
    public void setLang(String lang) {
        this.lang = lang;
    }

    public Integer getCount() {
        return count;
    }

    /**
     * The number of results to request per call (the count of the Twitter API): the tweets per page of a twitter-search
     * search, the tweets per poll of a twitter-timeline polling consumer, and the direct messages per request of a
     * twitter-directmessage consumer. It must be 1 or more. The CamelTwitterCount header overrides it for the
     * twitter-search producer.
     */
    public void setCount(Integer count) {
        this.count = count;
    }

    public Integer getNumberOfPages() {
        return numberOfPages;
    }

    /**
     * For twitter-search, the number of pages of results to read per poll or per producer call: each further page is
     * one more search request, and the reading stops early when there is no next page. A twitter-timeline polling
     * consumer sends it as the page of the timeline request, so it selects which page to read, not how many. The
     * CamelTwitterNumberOfPages header overrides it for the twitter-search producer. twitter-directmessage does not use
     * it.
     */
    public void setNumberOfPages(Integer numberOfPages) {
        this.numberOfPages = numberOfPages;
    }

    public boolean isSortById() {
        return sortById;
    }

    /**
     * Whether a consumer sorts the tweets of each poll by id, so the oldest is routed first. It sorts the tweets of
     * twitter-search and twitter-timeline consumers; the direct messages of twitter-directmessage keep the order of the
     * Twitter API, newest first. The twitter-search producer does not sort its list.
     */
    public void setSortById(boolean sortById) {
        this.sortById = sortById;
    }

    /**
     * The host name of an HTTP proxy to call the Twitter API through. When set, httpProxyPort must be set too. It
     * overrides the httpProxyHost of the component.
     */
    public void setHttpProxyHost(String httpProxyHost) {
        this.httpProxyHost = httpProxyHost;
    }

    public String getHttpProxyHost() {
        return httpProxyHost;
    }

    /**
     * The user name to authenticate on the HTTP proxy with, together with httpProxyPassword. It overrides the
     * httpProxyUser of the component.
     */
    public void setHttpProxyUser(String httpProxyUser) {
        this.httpProxyUser = httpProxyUser;
    }

    public String getHttpProxyUser() {
        return httpProxyUser;
    }

    /**
     * The password of httpProxyUser on the HTTP proxy. It overrides the httpProxyPassword of the component.
     */
    public void setHttpProxyPassword(String httpProxyPassword) {
        this.httpProxyPassword = httpProxyPassword;
    }

    public String getHttpProxyPassword() {
        return httpProxyPassword;
    }

    /**
     * The port of the HTTP proxy, required when httpProxyHost is set. It overrides the httpProxyPort of the component.
     */
    public void setHttpProxyPort(Integer httpProxyPort) {
        this.httpProxyPort = httpProxyPort;
    }

    public Integer getHttpProxyPort() {
        return httpProxyPort;
    }

    public Double getLongitude() {
        return longitude;
    }

    /**
     * The longitude, in decimal degrees, of the center of the area of a geographic search. A twitter-search consumer
     * sends the geocode of the search only when latitude, longitude and radius are all set. The twitter-search producer
     * and the other schemes do not use it.
     */
    public void setLongitude(Double longitude) {
        this.longitude = longitude;
    }

    public Double getLatitude() {
        return latitude;
    }

    /**
     * The latitude, in decimal degrees, of the center of the area of a geographic search. A twitter-search consumer
     * sends the geocode of the search only when latitude, longitude and radius are all set. The twitter-search producer
     * and the other schemes do not use it.
     */
    public void setLatitude(Double latitude) {
        this.latitude = latitude;
    }

    public Double getRadius() {
        return radius;
    }

    /**
     * The radius, in the unit of distanceMetric, of the area of a geographic search around latitude and longitude. A
     * twitter-search consumer sends the geocode of the search only when latitude, longitude and radius are all set. The
     * twitter-search producer and the other schemes do not use it.
     */
    public void setRadius(Double radius) {
        this.radius = radius;
    }

    public String getDistanceMetric() {
        return distanceMetric;
    }

    /**
     * The unit of radius in a geographic search: km for kilometers or mi for miles. Another value fails the creation of
     * the endpoint.
     */
    public void setDistanceMetric(String distanceMetric) {
        this.distanceMetric = distanceMetric;
    }

    /**
     * Whether every Twitter API call of the endpoint asks for the extended mode of tweets (tweet_mode=extended), so
     * that getText() of a tweet returns its full text, also beyond 140 characters, instead of a truncated text.
     */
    public void setExtendedMode(Boolean extendedMode) {
        this.extendedMode = extendedMode;
    }

    public boolean isExtendedMode() {
        return extendedMode;
    }

}
