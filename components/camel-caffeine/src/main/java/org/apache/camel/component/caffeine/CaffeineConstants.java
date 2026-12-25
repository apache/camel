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
package org.apache.camel.component.caffeine;

import org.apache.camel.spi.Metadata;

public interface CaffeineConstants {

    String ACTION_CLEANUP = "CLEANUP";
    String ACTION_PUT = "PUT";
    String ACTION_PUT_ALL = "PUT_ALL";
    String ACTION_GET = "GET";
    String ACTION_GET_ALL = "GET_ALL";
    String ACTION_INVALIDATE = "INVALIDATE";
    String ACTION_INVALIDATE_ALL = "INVALIDATE_ALL";
    String ACTION_AS_MAP = "AS_MAP";

    /**
     * The action to perform, which takes precedence over the action option.
     *
     * Possible values:
     *
     * * CLEANUP * PUT * PUT_ALL * GET * GET_ALL * INVALIDATE * INVALIDATE_ALL * AS_MAP
     */
    @Metadata(description = "The action to perform, which takes precedence over the action option.\n\nPossible values:\n\n* "
                            + ACTION_CLEANUP + "\n* "
                            + ACTION_PUT + "\n* " + ACTION_PUT_ALL + "\n* " + ACTION_GET + "\n* " + ACTION_GET_ALL + "\n* "
                            + ACTION_INVALIDATE + "\n* " + ACTION_INVALIDATE_ALL + "\n* " + ACTION_AS_MAP,
              javaType = "String")
    String ACTION = "CamelCaffeineAction";
    /**
     * Whether the action has put a result in the message body: true for GET when the key has a value, and for GET_ALL
     * and AS_MAP; false for the other actions.
     */
    @Metadata(description = "Whether the action has put a result in the message body: true for " + ACTION_GET
                            + " when the key has a value, and for " + ACTION_GET_ALL + " and " + ACTION_AS_MAP
                            + "; false for the other actions.",
              javaType = "Boolean")
    String ACTION_HAS_RESULT = "CamelCaffeineActionHasResult";
    /**
     * Set to true when the action has completed. A failing action fails the exchange instead.
     */
    @Metadata(description = "Set to true when the action has completed. A failing action fails the exchange instead.",
              javaType = "Boolean")
    String ACTION_SUCCEEDED = "CamelCaffeineActionSucceeded";
    /**
     * The key of the entry for GET, PUT and INVALIDATE, which takes precedence over the key option. The key is
     * converted to a String.
     */
    @Metadata(description = "The key of the entry for " + ACTION_GET + ", " + ACTION_PUT + " and " + ACTION_INVALIDATE
                            + ", which takes precedence over the key option. The key is converted to a String.")
    String KEY = "CamelCaffeineKey";
    /**
     * The keys to get for GET_ALL, which gets no entries without it, and the keys to invalidate for INVALIDATE_ALL,
     * which invalidates all the entries without it: a Set, any other Iterable or array, or a comma separated String of
     * keys. Each key is converted to a String, as the CamelCaffeineKey header. A value of another type fails the
     * exchange. AS_MAP sets it to the Set of the keys of the cache.
     */
    @Metadata(description = "The keys to get for " + ACTION_GET_ALL + ", which gets no entries without it, and the keys"
                            + " to invalidate for " + ACTION_INVALIDATE_ALL + ", which invalidates all the entries"
                            + " without it: a Set, any other Iterable or array, or a comma separated String of keys. Each"
                            + " key is converted to a String, as the " + KEY + " header. A value of another type fails"
                            + " the exchange. " + ACTION_AS_MAP + " sets it to the Set of"
                            + " the keys of the cache.",
              javaType = "Set")
    String KEYS = "CamelCaffeineKeys";
    /**
     * The value to store for PUT, or a Map of the entries to store for PUT_ALL, whose keys are converted to a String,
     * as the CamelCaffeineKey header. When not set, the message body is used.
     */
    @Metadata(description = "The value to store for " + ACTION_PUT + ", or a Map of the entries to store for "
                            + ACTION_PUT_ALL + ", whose keys are converted to a String, as the " + KEY + " header."
                            + " When not set, the message body is used.")
    String VALUE = "CamelCaffeineValue";
    /**
     * The value that PUT has replaced. Not set when the key had no value.
     */
    @Metadata(description = "The value that " + ACTION_PUT + " has replaced. Not set when the key had no value.")
    String OLD_VALUE = "CamelCaffeineOldValue";

}
