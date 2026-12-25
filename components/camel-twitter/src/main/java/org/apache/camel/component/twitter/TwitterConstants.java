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

import org.apache.camel.spi.Metadata;

/**
 * Defines common constants
 */
@Deprecated(since = "4.25")
public interface TwitterConstants {

    // The schemes
    String SCHEME_TIMELINE = "twitter-timeline";
    String SCHEME_SEARCH = "twitter-search";
    String SCHEME_DIRECT_MESSAGE = "twitter-directmessage";

    /**
     * The search query that the producer uses instead of the keywords of the endpoint.
     */
    @Metadata(description = "The search query that the producer uses instead of the keywords of the endpoint.",
              javaType = "String", applicableFor = SCHEME_SEARCH)
    String TWITTER_KEYWORDS = "CamelTwitterKeywords";
    /**
     * The language, as an ISO 639-1 code such as en, that the producer restricts the search to, instead of the lang
     * option.
     */
    @Metadata(description = "The language, as an ISO 639-1 code such as en, that the producer restricts the search to,"
                            + " instead of the lang option.",
              javaType = "String", applicableFor = SCHEME_SEARCH)
    String TWITTER_SEARCH_LANGUAGE = "CamelTwitterSearchLanguage";
    /**
     * The number of tweets per page of results that the producer requests, instead of the count option.
     */
    @Metadata(description = "The number of tweets per page of results that the producer requests, instead of the count"
                            + " option.",
              javaType = "Integer", applicableFor = SCHEME_SEARCH)
    String TWITTER_COUNT = "CamelTwitterCount";
    /**
     * The number of pages of results that the producer reads, instead of the numberOfPages option.
     */
    @Metadata(description = "The number of pages of results that the producer reads, instead of the numberOfPages"
                            + " option.",
              javaType = "Integer", applicableFor = SCHEME_SEARCH)
    String TWITTER_NUMBER_OF_PAGES = "CamelTwitterNumberOfPages";
    /**
     * The since id of the search of the producer, instead of the sinceId option: only tweets with a greater id are
     * returned.
     */
    @Metadata(description = "The since id of the search of the producer, instead of the sinceId option: only tweets"
                            + " with a greater id are returned.",
              javaType = "Long", applicableFor = SCHEME_SEARCH)
    String TWITTER_SINCEID = "CamelTwitterSinceId";
    /**
     * The max id of the search of the producer: only tweets with an id up to this one are returned, for example to page
     * back through older tweets.
     */
    @Metadata(description = "The max id of the search of the producer: only tweets with an id up to this one are"
                            + " returned, for example to page back through older tweets.",
              javaType = "Long", applicableFor = SCHEME_SEARCH)
    String TWITTER_MAXID = "CamelTwitterMaxId";
    /**
     * The screen name of the user that the producer sends the direct message to, instead of the user of the endpoint
     * URI.
     */
    @Metadata(description = "The screen name of the user that the producer sends the direct message to, instead of"
                            + " the user of the endpoint URI.",
              javaType = "String", applicableFor = SCHEME_DIRECT_MESSAGE)
    String TWITTER_USER = "CamelTwitterUser";
    String TWITTER_USER_ROLE = "CamelTwitterUserRole";
    /**
     * What the consumer received: STATUS for a tweet of twitter-search or twitter-timeline, DIRECT_MESSAGE for a direct
     * message of twitter-directmessage.
     */
    @Metadata(description = "What the consumer received: STATUS for a tweet of twitter-search or"
                            + " twitter-timeline, DIRECT_MESSAGE for a direct message of twitter-directmessage.",
              javaType = "String")
    String TWITTER_EVENT_TYPE = "CamelTwitterEventType";
}
